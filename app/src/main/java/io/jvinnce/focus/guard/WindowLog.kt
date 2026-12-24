package io.jvinnce.focus.guard

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The windows the guard has seen, for the hidden debug screen. Kept in memory only. Visible text is
 * recorded just for packages the guard table already covers, so nothing private from other apps is kept.
 */
object WindowLog {
    data class Entry(
        val time: Long,
        val packageName: String,
        val className: String,
        val title: String,
        val outcome: String,
        val texts: List<String> = emptyList(),
    )

    private const val LIMIT = 200
    private val entries = ArrayDeque<Entry>()

    @Synchronized
    fun add(entry: Entry) {
        entries.addLast(entry)
        while (entries.size > LIMIT) entries.removeFirst()
    }

    @Synchronized
    fun newestFirst(): List<Entry> = entries.reversed()

    @Synchronized
    fun clear() = entries.clear()

    fun format(entry: Entry): String = buildString {
        append(SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(entry.time)))
        append("  ").append(entry.outcome)
        append("\npackage: ").append(entry.packageName)
        append("\nclass: ").append(entry.className)
        if (entry.title.isNotEmpty()) append("\ntitle: ").append(entry.title)
        if (entry.texts.isNotEmpty()) append("\ntext: ").append(entry.texts.joinToString(" | "))
    }
}
