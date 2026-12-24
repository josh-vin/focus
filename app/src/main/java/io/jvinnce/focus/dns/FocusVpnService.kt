package io.jvinnce.focus.dns

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import io.jvinnce.focus.MainActivity
import io.jvinnce.focus.R
import io.jvinnce.focus.core.AppDomains
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.health.Heartbeat
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A VPN that carries only DNS. Apps are told to use a DNS server that does not exist, [DNS_ADDRESS], and
 * only that address is routed here. All other traffic goes out as usual. Nothing leaves the phone except
 * the lookups forwarded to 1.1.1.1 or 9.9.9.9.
 */
class FocusVpnService : VpnService() {
    private lateinit var state: FocusState

    @Volatile
    private var tunnel: ParcelFileDescriptor? = null

    /** Closing this end wakes the reader. Closing the tunnel alone would leave it blocked. */
    @Volatile
    private var stopSignal: ParcelFileDescriptor? = null
    private var worker: Thread? = null

    override fun onCreate() {
        super.onCreate()
        state = FocusState.get(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android also starts this service itself: after a kill, or when set as the always-on VPN
        val foreground = intent?.action != ACTION_STOP && runCatching { showForeground() }
            .onFailure { Log.w(TAG, "Not allowed to run in the foreground", it) }.isSuccess
        if (!foreground || !state.isGuarding) {
            shutDown()
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker?.isAlive != true) worker = thread(name = "focus-dns") { run() }
        return START_STICKY
    }

    private fun run() {
        try {
            val startedAt = SystemClock.elapsedRealtime()
            val filter = loadFilter()
            Log.i(TAG, "Blocklist loaded in ${SystemClock.elapsedRealtime() - startedAt} ms")
            val descriptor = establish() ?: return // consent was taken away; the heartbeat reports it
            tunnel = descriptor
            isRunning = true
            Heartbeat.tickSoon(this)
            forwardUntilClosed(descriptor, filter)
        } catch (e: Exception) {
            Log.w(TAG, "DNS filter stopped", e)
        } finally {
            isRunning = false
            closeTunnel()
        }
    }

    private fun establish(): ParcelFileDescriptor? {
        // Also makes us the current VPN app. Without that, establish() fails even with consent.
        if (prepare(this) != null) {
            Log.w(TAG, "No consent for the VPN")
            return null
        }
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .addAddress(TUNNEL_ADDRESS, 32)
            .addDnsServer(DNS_ADDRESS)
            .addRoute(DNS_ADDRESS, 32)
            // Without this, giving the tunnel only an IPv4 address would block all IPv6 traffic
            .allowFamily(OsConstants.AF_INET6)
            .setMtu(MTU)
            .setBlocking(false)
            // Our own lookups go straight to the real servers, not back into the tunnel
            .addDisallowedApplication(packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        return builder.establish()
    }

    private fun forwardUntilClosed(descriptor: ParcelFileDescriptor, filter: DnsFilter) {
        val input = FileInputStream(descriptor.fileDescriptor)
        val output = FileOutputStream(descriptor.fileDescriptor)
        val resolver = UpstreamResolver(protectUdp = { protect(it) }, protectTcp = { protect(it) })
        // When the queue is full, queries are dropped and the app's resolver retries
        val pool = ThreadPoolExecutor(
            4, 24, 30, TimeUnit.SECONDS, ArrayBlockingQueue(128), ThreadPoolExecutor.DiscardOldestPolicy()
        )
        val buffer = ByteArray(MTU)
        val (stopReader, stopWriter) = ParcelFileDescriptor.createPipe()
        stopSignal = stopWriter
        val tunnelPoll = pollFor(descriptor)
        val stopPoll = pollFor(stopReader)
        try {
            while (!Thread.currentThread().isInterrupted) {
                Os.poll(arrayOf(tunnelPoll, stopPoll), -1)
                if (stopPoll.revents.toInt() != 0) break
                if (tunnelPoll.revents.toInt() and OsConstants.POLLIN == 0) {
                    if (tunnelPoll.revents.toInt() != 0) break // the tunnel is gone
                    continue
                }
                val length = input.read(buffer)
                if (length <= 0) continue
                val datagram = DnsPacket.parseUdp(buffer, length) ?: continue
                if (datagram.destinationPort != DnsPacket.DNS_PORT) continue
                pool.execute {
                    val answer = runCatching { answer(datagram.payload, filter, resolver) }.getOrNull()
                    if (answer != null) runCatching {
                        val packet = DnsPacket.reply(datagram, answer)
                        synchronized(output) { output.write(packet) }
                    }
                }
            }
        } finally {
            pool.shutdownNow()
            runCatching { stopReader.close() }
        }
    }

    private fun pollFor(descriptor: ParcelFileDescriptor) = StructPollfd().apply {
        fd = descriptor.fileDescriptor
        events = OsConstants.POLLIN.toShort()
    }

    private fun answer(query: ByteArray, filter: DnsFilter, resolver: UpstreamResolver): ByteArray? {
        // A query we cannot read must not be forwarded, or it would be a way around the filter
        val question = DnsPacket.parseQuestion(query)
            ?: return DnsPacket.errorResponse(query, null, DnsPacket.RCODE_FORMAT_ERROR)
        if (state.isBlocking && filter.isBlocked(question.name, currentAppDomains()))
            return DnsPacket.errorResponse(query, question, DnsPacket.RCODE_NXDOMAIN)
        val answer = resolver.resolve(query, question)
            ?: return DnsPacket.errorResponse(query, question, DnsPacket.RCODE_SERVER_FAILURE)
        return if (answer.size <= MTU - 28) answer else DnsPacket.errorResponse(query, question, DnsPacket.RCODE_SERVER_FAILURE)
    }

    @Volatile
    private var appDomains: Pair<Set<String>, DomainSet> = emptySet<String>() to DomainSet()

    /** Domains of allowed apps and the current pass, rebuilt only when that list changes. */
    private fun currentAppDomains(): DomainSet {
        val packages = (state.allowedApps + listOfNotNull(state.pass?.packageName)).toSet()
        val cached = appDomains
        if (cached.first == packages) return cached.second
        val domains = DomainSet.parse(AppDomains.forPackages(packages).asSequence())
        appDomains = packages to domains
        return domains
    }

    private fun loadFilter() = DnsFilter(
        blocked = loadSet("blocklist.txt", 200_000),
        allowed = loadSet("allowed_domains.txt", 16),
        dohServers = loadSet("doh_servers.txt", 64),
    )

    private fun loadSet(asset: String, expected: Int) =
        assets.open(asset).bufferedReader().useLines { DomainSet.parse(it, expected) }

    private fun showForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.vpn_channel), NotificationManager.IMPORTANCE_MIN)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_status)
            .setContentTitle(getString(R.string.vpn_notification))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        else
            startForeground(1, notification)
    }

    /** Another VPN took over, or the user disconnected this one. */
    override fun onRevoke() {
        shutDown()
        super.onRevoke()
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    private fun shutDown() {
        worker?.interrupt()
        runCatching { stopSignal?.close() }
        stopSignal = null
        isRunning = false
    }

    private fun closeTunnel() {
        runCatching { tunnel?.close() }
        tunnel = null
    }

    companion object {
        private const val TAG = "FocusVpnService"
        private const val CHANNEL = "filter"
        private const val ACTION_STOP = "io.jvinnce.focus.STOP_VPN"
        private const val TUNNEL_ADDRESS = "10.111.222.1"
        private const val DNS_ADDRESS = "10.111.222.2"

        /** Larger than a normal network's, because answers never leave the phone in this form. */
        private const val MTU = 8192

        @Volatile
        var isRunning = false
            private set

        /** Safe to call at any time. Does nothing when the filter is already running. */
        fun start(context: Context) {
            if (isRunning) return
            // Android may refuse a start from the background. The next heartbeat tries again.
            runCatching { context.startForegroundService(Intent(context, FocusVpnService::class.java)) }
                .onFailure { Log.w(TAG, "Could not start the DNS filter", it) }
        }

        fun stop(context: Context) {
            if (!isRunning) return
            runCatching { context.startService(Intent(context, FocusVpnService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
