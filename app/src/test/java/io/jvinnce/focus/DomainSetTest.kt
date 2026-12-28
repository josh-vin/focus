package io.jvinnce.focus

import io.jvinnce.focus.core.AppDomains
import io.jvinnce.focus.dns.DnsFilter
import io.jvinnce.focus.dns.DomainSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DomainSetTest {
    private fun set(vararg domains: String) = DomainSet.parse(domains.asSequence())

    @Test
    fun coversTheDomainAndItsSubdomains() {
        val set = set("instagram.com", "ads.example.org")
        for (name in listOf("instagram.com", "www.instagram.com", "a.b.c.instagram.com", "WWW.Instagram.Com", "ads.example.org"))
            assertTrue(name, set.covers(name))
        for (name in listOf("notinstagram.com", "instagram.com.evil.net", "com", "example.org", "xads.example.org", "", "."))
            assertFalse(name, set.covers(name))
    }

    @Test
    fun parsesCommentsAndBlankLines() {
        val set = DomainSet.parse("# title\n\n  one.com  # note\ntwo.com.\none.com\n".lineSequence())
        assertEquals(2, set.size)
        assertTrue(set.covers("one.com") && set.covers("two.com"))
    }

    @Test
    fun growsWithoutLosingEntries() {
        val set = DomainSet()
        repeat(50_000) { set.add("site$it.example") }
        assertEquals(50_000, set.size)
        repeat(50_000) { assertTrue(set.covers("www.site$it.example")) }
        repeat(50_000) { assertFalse(set.covers("other$it.example")) }
    }

    @Test
    fun emptySetCoversNothing() = assertFalse(DomainSet().covers("example.com"))

    @Test
    fun allowListWinsOverBlocklistButNotOverDoh() {
        val filter = DnsFilter(
            blocked = set("ads.com", "facebook.com", "instagram.com"),
            allowed = set("good.ads.com", "dns.google"),
            dohServers = set("dns.google"),
        )
        val none = DomainSet()
        assertTrue(filter.isBlocked("x.ads.com", none))
        assertFalse(filter.isBlocked("cdn.good.ads.com", none))
        assertFalse(filter.isBlocked("example.com", none))
        assertTrue(filter.isBlocked("dns.google", none))
    }

    @Test
    fun anApprovedSocialAppGetsItsDomainsBack() {
        val filter = DnsFilter(set("instagram.com", "tiktok.com"), DomainSet(), DomainSet())
        val instagram = DomainSet.parse(AppDomains.forPackages(listOf("com.instagram.android")).asSequence())
        assertFalse(filter.isBlocked("i.instagram.com", instagram))
        assertTrue(filter.isBlocked("www.tiktok.com", instagram))
    }

    @Test
    fun bundledDohListCoversTheCommonServers() {
        val doh = File("src/main/assets/doh_servers.txt").useLines { DomainSet.parse(it) }
        for (name in listOf(
            "dns.google", "cloudflare-dns.com", "mozilla.cloudflare-dns.com", "chrome.cloudflare-dns.com",
            "doh.opendns.com", "dns.quad9.net", "abc123.dns.nextdns.io", "use-application-dns.net",
        )) assertTrue(name, doh.covers(name))
        for (name in listOf("google.com", "cloudflare.com", "www.opendns.com")) assertFalse(name, doh.covers(name))
    }

    @Test
    fun hashesFromTheBuildMatchTheSameDomains() {
        // blocklist.gradle checks its own hash against this value
        assertEquals(-3594799236722526008L, DomainSet.hashOf("instagram.com"))
        val names = listOf("instagram.com", "ads.example.org")
        val bytes = java.nio.ByteBuffer.allocate(16).apply { names.forEach { putLong(DomainSet.hashOf(it)) } }.array()
        val set = DomainSet.fromHashes(bytes)
        assertEquals(2, set.size)
        assertTrue(set.covers("www.Instagram.com"))
        assertTrue(set.covers("ads.example.org"))
        assertFalse(set.covers("example.org"))
    }
}
