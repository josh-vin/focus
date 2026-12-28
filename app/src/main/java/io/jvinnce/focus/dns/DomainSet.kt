package io.jvinnce.focus.dns

import java.nio.ByteBuffer

/**
 * A set of domains where each entry also covers its subdomains.
 *
 * Stored as 64-bit hashes in an open-addressing table: about 4 MB for the full blocklist instead of
 * 25 MB or more as strings. Names are hashed from the last character to the first, so one pass over a
 * name yields the hash of every parent domain on the way. With 200,000 entries, the chance that an
 * unrelated name collides is about 1 in 10^14.
 */
class DomainSet(expected: Int = 16) {
    private var table = LongArray(tableSizeFor(expected))
    private var hasZero = false
    var size = 0
        private set

    fun add(domain: String) {
        if (domain.isNotEmpty()) addHash(hashOf(domain))
    }

    /** True if [domain] or any parent of it is in the set. */
    fun covers(domain: String): Boolean {
        if (size == 0) return false
        var hash = SEED
        for (i in domain.indices.reversed()) {
            if (domain[i] == '.' && containsHash(hash)) return true
            hash = mix(hash, domain[i])
        }
        return domain.isNotEmpty() && containsHash(hash)
    }

    private fun addHash(hash: Long) {
        if (hash == 0L) {
            if (!hasZero) size++
            hasZero = true
            return
        }
        if ((size + 1) * 2 > table.size) grow()
        val slot = slotOf(table, hash)
        if (table[slot] == hash) return
        table[slot] = hash
        size++
    }

    private fun containsHash(hash: Long) = if (hash == 0L) hasZero else table[slotOf(table, hash)] == hash

    private fun slotOf(table: LongArray, hash: Long): Int {
        val mask = table.size - 1
        var slot = (hash xor (hash ushr 32)).toInt() and mask
        while (table[slot] != 0L && table[slot] != hash) slot = (slot + 1) and mask
        return slot
    }

    private fun grow() {
        val bigger = LongArray(table.size * 2)
        for (hash in table) if (hash != 0L) bigger[slotOf(bigger, hash)] = hash
        table = bigger
    }

    companion object {
        private const val SEED = -0x340d631b7bdddcdbL
        private const val PRIME = 0x100000001b3L

        /** app/blocklist.gradle computes the same hash. Change both together. */
        fun hashOf(domain: String): Long {
            var hash = SEED
            for (i in domain.indices.reversed()) hash = mix(hash, domain[i])
            return hash
        }

        private fun mix(hash: Long, char: Char): Long {
            val lower = if (char in 'A'..'Z') char + 32 else char
            return (hash xor lower.code.toLong()) * PRIME // FNV-1a
        }

        /**
         * Reads hashes prepared at build time. Hashing 180,000 names on the phone can take over ten seconds
         * right after a restart, and nothing is filtered until it is done.
         */
        fun fromHashes(bytes: ByteArray): DomainSet {
            val hashes = ByteBuffer.wrap(bytes).asLongBuffer()
            val set = DomainSet(hashes.remaining())
            while (hashes.hasRemaining()) set.addHash(hashes.get())
            return set
        }

        private fun tableSizeFor(expected: Int): Int {
            var size = 32
            while (size < expected * 2) size *= 2
            return size
        }

        /** Reads one domain per line. Blank lines and # comments are skipped. */
        fun parse(lines: Sequence<String>, expected: Int = 16): DomainSet {
            val set = DomainSet(expected)
            for (line in lines) {
                val domain = line.substringBefore('#').trim().trimEnd('.')
                if (domain.isNotEmpty()) set.add(domain)
            }
            return set
        }
    }
}

/** Decides what happens to a DNS query. */
class DnsFilter(
    private val blocked: DomainSet,
    private val allowed: DomainSet,
    private val dohServers: DomainSet,
) {
    /**
     * DNS-over-HTTPS servers are always blocked, since reaching one would bypass this filter.
     * After that, an allowed domain wins over the blocklist.
     */
    fun isBlocked(name: String, appDomains: DomainSet): Boolean = when {
        dohServers.covers(name) -> true
        allowed.covers(name) || appDomains.covers(name) -> false
        else -> blocked.covers(name)
    }
}
