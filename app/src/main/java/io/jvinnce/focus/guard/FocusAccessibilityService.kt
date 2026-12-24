package io.jvinnce.focus.guard

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import io.jvinnce.focus.MainActivity
import io.jvinnce.focus.R
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.core.SystemPackages
import io.jvinnce.focus.core.isDefaultHome
import io.jvinnce.focus.health.Heartbeat
import io.jvinnce.focus.health.Requirement

/** Sends the user home when an app that is not on the list, or a guarded settings page, opens. */
class FocusAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var state: FocusState
    private lateinit var system: SystemPackages
    private lateinit var matcher: GuardMatcher

    /** The last real activity seen, as opposed to a dialog or popup inside it. */
    private var activityPackage = ""
    private var activityClass = ""
    private var activityTitle = ""

    private var watchingContent = false
    private var contentCheckPending = false
    private var hiddenCheckPending = false
    private var lastHiddenTitles = emptyList<String>()
    private var lastToastAt = 0L
    private var lastGuardAt = 0L

    override fun onServiceConnected() {
        state = FocusState.get(this)
        system = SystemPackages(this)
        matcher = GuardMatcher(getString(R.string.app_name))
        instance = this
        Heartbeat.tickSoon(this)
        handler.postDelayed(::checkForeground, 500)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!::state.isInitialized) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) return checkHiddenSoon()
        val pkg = event.packageName?.toString() ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> onWindow(pkg, event)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> if (pkg in GuardRules.watchedPackages) checkContentSoon(pkg)
        }
    }

    private fun onWindow(pkg: String, event: AccessibilityEvent) {
        val className = event.className?.toString().orEmpty()
        val title = event.text.joinToString(" ").trim()
        val isActivity = isActivity(pkg, className)
        if (isActivity) {
            activityPackage = pkg
            activityClass = className
            activityTitle = title
            watchContent(pkg in GuardRules.watchedPackages)
        }

        val approved = isApproved(pkg)
        val outcome = when {
            !state.isBlocking -> "not blocking"
            approved -> "allowed"
            else -> "not on list"
        }
        WindowLog.add(WindowLog.Entry(System.currentTimeMillis(), pkg, className, title, outcome))

        if (state.isBlocking && !approved) {
            // Popups and overlays from other apps also send this event. Only act on what is in front.
            if (isActivity || isInFront(pkg)) block()
            else handler.postDelayed({ if (!isApproved(pkg) && isInFront(pkg)) block() }, 300)
            return
        }

        if (pkg in GuardRules.watchedPackages) {
            // The page's text often arrives after the window does
            for (delay in longArrayOf(0, 150, 400, 900)) handler.postDelayed({ checkGuard(pkg, className, title) }, delay)
        }
    }

    // ---- Allow list ----

    private fun isApproved(pkg: String) = system.isAlwaysAllowed(pkg) || state.isAppApproved(pkg)

    private fun block() {
        goHome()
        toast(R.string.not_on_your_list)
        // Some apps restart themselves or bring up a second activity
        handler.postDelayed(::checkForeground, 700)
    }

    /** Looks at what is on screen now. Used when a pass or pause ends, since no event fires then. */
    fun checkForeground() {
        if (!::state.isInitialized || !state.isBlocking) return
        val blocked = foregroundPackages().any { !isApproved(it) }
        if (blocked) {
            goHome()
            toast(R.string.not_on_your_list)
        }
    }

    fun recheckAfter(delayMs: Long) {
        handler.postDelayed(::checkForeground, delayMs + 500)
    }

    private fun isInFront(pkg: String) = pkg in foregroundPackages()

    /** Packages of every app window, which covers split screen. Picture-in-picture is left alone. */
    private fun foregroundPackages(): Set<String> = buildSet {
        rootInActiveWindow?.packageName?.let { add(it.toString()) }
        for (window in windows) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION || window.isInPictureInPictureMode) continue
            window.root?.packageName?.let { add(it.toString()) }
        }
    }

    // ---- Guard ----

    private fun checkContentSoon(pkg: String) {
        if (contentCheckPending) return
        contentCheckPending = true
        handler.postDelayed({
            contentCheckPending = false
            checkGuard(pkg, "", "")
        }, 200)
    }

    /** Pages with hidden content send no events of their own, only a change in the list of windows. */
    private fun checkHiddenSoon() {
        if (hiddenCheckPending) return
        hiddenCheckPending = true
        handler.postDelayed({
            hiddenCheckPending = false
            val titles = hiddenTitles()
            if (titles.isNotEmpty() && titles != lastHiddenTitles)
                WindowLog.add(WindowLog.Entry(System.currentTimeMillis(), Packages.HIDDEN, "", titles.joinToString(" / "), "content hidden by Android"))
            lastHiddenTitles = titles
            checkGuard(Packages.HIDDEN, "", "")
        }, 200)
    }

    private fun checkGuard(pkg: String, eventClass: String, eventTitle: String) {
        // Several checks are queued per window. Give the last action time to finish, or a second "back"
        // would land on whatever is underneath.
        if (!state.isGuarding || SystemClock.elapsedRealtime() - lastGuardAt < GUARD_COOLDOWN_MS) return
        val snapshot = snapshot(pkg, eventClass, eventTitle) ?: return
        val rule = matcher.match(snapshot, openRepairs()) ?: return
        WindowLog.add(
            WindowLog.Entry(
                System.currentTimeMillis(), pkg, snapshot.classNames.joinToString(", "),
                snapshot.titles.joinToString(" / "), "guard: ${rule.id}", snapshot.texts.take(40),
            )
        )
        // Back first, so the page is gone when Settings is opened again. Home alone would leave it on top.
        lastGuardAt = SystemClock.elapsedRealtime()
        performGlobalAction(GLOBAL_ACTION_BACK)
        activityClass = ""
        activityTitle = ""
        handler.postDelayed(::goHome, 120)
        handler.postDelayed({ checkGuard(pkg, "", "") }, GUARD_COOLDOWN_MS + 50)
        toast(R.string.guarded_page)
    }

    private fun openRepairs(): Set<Repair> {
        val repair = state.currentRepair() ?: return emptySet()
        // Closes by itself as soon as the thing being repaired is on again
        val stillOff = Requirement.entries.any { it.repair == repair && !it.isMet(this) }
        return if (stillOff) setOf(repair) else emptySet()
    }

    private fun hiddenTitles(): List<String> =
        windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root == null }
            .mapNotNull { it.title?.toString() }

    private fun snapshot(pkg: String, eventClass: String, eventTitle: String): WindowSnapshot? {
        if (pkg == Packages.HIDDEN) {
            val hidden = hiddenTitles()
            return if (hidden.isEmpty()) null else WindowSnapshot(pkg, titles = hidden)
        }
        val texts = LinkedHashSet<String>()
        val titles = LinkedHashSet<String>()
        var found = false
        for (window in windows) {
            val root = window.root ?: continue
            if (root.packageName?.toString() != pkg) continue
            found = true
            window.title?.let { titles.add(it.toString()) }
            collectText(root, texts, titles)
        }
        if (!found) {
            val root = rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg } ?: return null
            collectText(root, texts, titles)
        }
        val classes = mutableListOf(eventClass)
        if (activityPackage == pkg) {
            classes += activityClass
            titles += activityTitle
        }
        if (eventTitle.isNotEmpty()) titles += eventTitle
        return WindowSnapshot(pkg, classes.filter { it.isNotEmpty() }, titles.filter { it.isNotEmpty() }, texts)
    }

    private fun collectText(root: AccessibilityNodeInfo, texts: MutableSet<String>, titles: MutableSet<String>) {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited++ < MAX_NODES) {
            val node = queue.removeFirst()
            node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { texts.add(it) }
            node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
                texts.add(it)
                // Settings puts the page title in the description of its collapsing toolbar
                if (node.viewIdResourceName?.endsWith("/collapsing_toolbar") == true) titles.add(it)
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
    }

    /** Content events are frequent, so they are only requested while a guarded package is open. */
    private fun watchContent(enabled: Boolean) {
        if (enabled == watchingContent) return
        val info: AccessibilityServiceInfo = serviceInfo ?: return
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOWS_CHANGED or
                (if (enabled) AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED else 0)
        serviceInfo = info
        watchingContent = enabled
    }

    // ---- Helpers ----

    private fun isActivity(pkg: String, className: String) = className.isNotEmpty() && runCatching {
        packageManager.getActivityInfo(ComponentName(pkg, className), 0)
    }.isSuccess

    private fun goHome() {
        // If another launcher is the default, "home" would open that one, which is blocked too
        if (isDefaultHome()) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun toast(message: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastToastAt < 2_000) return
        lastToastAt = now
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacksAndMessages(null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val MAX_NODES = 800
        private const val GUARD_COOLDOWN_MS = 700L

        /** The running service, or null when it is switched off. */
        @Volatile
        var instance: FocusAccessibilityService? = null
            private set
    }
}
