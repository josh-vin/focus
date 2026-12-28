package io.jvinnce.focus.core

/**
 * The setup pages, in order. The current one is saved by name, so an update that adds, removes or moves
 * pages does not put someone on the wrong one. Do not rename these.
 */
enum class SetupStep {
    INTRO,
    REASON,
    RESTRICTED,
    ACCESSIBILITY,
    ADMIN,
    NOTIFICATIONS,
    VPN,
    BATTERY,
    APPS,
    NOTIFICATION_APPS,

    /** Last, so the phone keeps its usual home screen until everything else is ready. */
    HOME,
    FINISH,
}
