package io.jvinnce.focus.guard

/** What is known about a window: its package, recent class names, title and visible text. */
data class WindowSnapshot(
    val packageName: String,
    val classNames: Collection<String> = emptyList(),
    val titles: Collection<String> = emptyList(),
    val texts: Collection<String> = emptyList(),
)

class GuardMatcher(private val appName: String, private val rules: List<GuardRule> = GuardRules.all) {

    /** The first rule [window] matches, or null. Rules tied to an [openRepairs] entry are skipped. */
    fun match(window: WindowSnapshot, openRepairs: Set<Repair> = emptySet()): GuardRule? =
        rules.firstOrNull { rule ->
            window.packageName in rule.packages
                    && (rule.repair == null || rule.repair !in openRepairs)
                    && matches(rule, window)
        }

    private fun matches(rule: GuardRule, window: WindowSnapshot): Boolean {
        if (rule.classes.any { part -> window.classNames.any { it.contains(part) } }) return true
        return rule.text.isNotEmpty() && rule.text.all { group -> group.any { hit(it, window) } }
    }

    private fun hit(pattern: String, window: WindowSnapshot): Boolean {
        val wanted = pattern.replace("{app}", appName)
        if (wanted.startsWith("title:"))
            return window.titles.any { it.trim().equals(wanted.removePrefix("title:"), ignoreCase = true) }
        if (wanted.length > 2 && wanted.startsWith("*") && wanted.endsWith("*")) {
            val part = wanted.substring(1, wanted.length - 1)
            return window.texts.any { it.contains(part, ignoreCase = true) }
        }
        return window.texts.any { it.trim().equals(wanted, ignoreCase = true) }
    }
}
