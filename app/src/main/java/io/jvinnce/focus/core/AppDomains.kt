package io.jvinnce.focus.core

/**
 * Domains an app needs that the social blocklist would otherwise block. They are unblocked while the
 * app is on the allow list or has a temporary pass; without this, an approved WhatsApp could open but
 * not connect. DNS cannot tell apps apart, so a browser can reach these domains too in that time.
 */
object AppDomains {
    private val meta = listOf("facebook.com", "facebook.net", "fbcdn.net", "fbsbx.com", "fb.com", "fb.me", "meta.com")
    private val instagram = meta + listOf("instagram.com", "cdninstagram.com", "ig.me")
    private val whatsapp = listOf("whatsapp.com", "whatsapp.net", "wa.me", "graph.facebook.com", "fbcdn.net")
    private val x = listOf("x.com", "twitter.com", "twimg.com", "t.co", "pscp.tv")
    private val tiktok = listOf(
        "tiktok.com", "tiktokv.com", "tiktokv.us", "tiktokcdn.com", "tiktokcdn-us.com", "ttwstatic.com",
        "byteoversea.com", "ibyteimg.com", "ibytedtos.com", "muscdn.com", "musical.ly",
    )

    private val byPackage: Map<String, List<String>> = mapOf(
        "com.whatsapp" to whatsapp,
        "com.whatsapp.w4b" to whatsapp,
        "com.instagram.android" to instagram,
        "com.instagram.lite" to instagram,
        "com.instagram.barcelona" to instagram + listOf("threads.net", "threads.com"),
        "com.facebook.katana" to meta,
        "com.facebook.lite" to meta,
        "com.facebook.orca" to meta + listOf("messenger.com", "m.me"),
        "com.facebook.mlite" to meta + listOf("messenger.com", "m.me"),
        "com.twitter.android" to x,
        "com.twitter.android.lite" to x,
        "com.zhiliaoapp.musically" to tiktok,
        "com.ss.android.ugc.trill" to tiktok,
        "com.snapchat.android" to listOf("snapchat.com", "snap.com", "sc-cdn.net", "snapkit.com", "sc-static.net"),
        "com.reddit.frontpage" to listOf("reddit.com", "redd.it", "redditmedia.com", "redditstatic.com", "reddituploads.com"),
        "com.pinterest" to listOf("pinterest.com", "pinimg.com", "pin.it"),
        "com.linkedin.android" to listOf("linkedin.com", "licdn.com", "lnkd.in"),
        "com.tumblr" to listOf("tumblr.com", "tumblr.co"),
        "com.discord" to listOf("discord.com", "discord.gg", "discordapp.com", "discordapp.net", "discord.media"),
        "tv.twitch.android.app" to listOf("twitch.tv", "ttvnw.net", "jtvnw.net"),
        "com.vkontakte.android" to listOf("vk.com", "vk.ru", "userapi.com", "vk-cdn.net"),
        "org.telegram.messenger" to listOf("telegram.org", "t.me", "telegram.me"),
        "com.google.android.youtube" to listOf("youtube.com", "youtu.be", "ytimg.com", "googlevideo.com"),
    )

    fun forPackages(packages: Collection<String>): Set<String> =
        packages.flatMapTo(mutableSetOf()) { byPackage[it].orEmpty() }
}
