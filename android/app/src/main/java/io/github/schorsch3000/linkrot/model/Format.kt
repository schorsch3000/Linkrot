package io.github.schorsch3000.linkrot.model

import io.github.schorsch3000.linkrot.api.Limits
import io.github.schorsch3000.linkrot.api.Quota
import java.util.Locale

/** Texts as the CLI and the download page write them. */
object Format {
    /** 1024 based, like the download page and `lr ls`: "4 B", "1.5 KiB", "12.3 MiB". */
    fun bytes(n: Long): String {
        if (n < 1024) return "$n B"
        var value = n.toDouble()
        var exp = 0
        while (value >= 1024 && exp < 4) {
            value /= 1024
            exp++
        }
        return String.format(Locale.ROOT, "%.1f %ciB", value, "KMGT"[exp - 1])
    }

    /** 1000 based, like the quota is configured: "100 GB" is what "100gb" says. */
    fun decimalBytes(n: Long): String {
        if (n < 1000) return "$n B"
        var value = n.toDouble()
        var exp = 0
        while (value >= 1000 && exp < 4) {
            value /= 1000
            exp++
        }
        return String.format(Locale.ROOT, "%.1f %cB", value, "KMGT"[exp - 1])
    }

    /** The time until [at] (unix seconds): "6d 23h", "5h", "<1h", "expired". */
    fun remaining(at: Long, now: Long): String {
        val seconds = at - now
        return when {
            seconds <= 0 -> "expired"
            seconds < 3600 -> "<1h"
            seconds < 86400 -> "${seconds / 3600}h"
            else -> {
                val days = seconds / 86400
                val hours = seconds % 86400 / 3600
                if (hours == 0L) "${days}d" else "${days}d ${hours}h"
            }
        }
    }

    fun quota(q: Quota): String {
        val limit = q.limit ?: return "${decimalBytes(q.used)} used, no limit"
        val percent = if (limit > 0) " (${q.used * 100 / limit}%)" else ""
        return "${decimalBytes(q.used)} of ${decimalBytes(limit)} used$percent"
    }
}

/** A lifetime to pick: [value] as the server takes it ("1d"), [label] for the chip. */
data class Lifetime(val value: String, val seconds: Long, val label: String)

object Lifetimes {
    private val UNITS = mapOf('h' to 3600L, 'd' to 86400L, 'w' to 7 * 86400L, 'm' to 30 * 86400L, 'y' to 365 * 86400L)
    private val NAMES = mapOf('h' to "hour", 'd' to "day", 'w' to "week", 'm' to "month", 'y' to "year")
    private val PRESETS = listOf("1h", "1d", "1w", "1m", "1y")

    /** Seconds of a duration like 2d (docs/SERVER.md, Durations), null if it is none. */
    fun seconds(value: String): Long? {
        val match = Regex("^([1-9][0-9]{0,5})([hdwmy])$").matchEntire(value) ?: return null
        return match.groupValues[1].toLong() * UNITS.getValue(match.groupValues[2][0])
    }

    fun label(value: String): String {
        val n = value.dropLast(1).toLongOrNull() ?: return value
        val name = NAMES[value.last()] ?: return value
        return if (n == 1L) "1 $name" else "$n ${name}s"
    }

    private fun of(value: String): Lifetime? = seconds(value)?.let { Lifetime(value, it, label(value)) }

    /** The presets the host allows, its default and its maximum among them, shortest first. */
    fun choices(limits: Limits): List<Lifetime> {
        val max = limits.rmAfter.maxSeconds
        val all = (PRESETS + limits.rmAfter.default + limits.rmAfter.max).mapNotNull(::of).filter { it.seconds <= max }
        return all.distinctBy { it.seconds }.sortedBy { it.seconds }
    }

    fun default(limits: Limits): Lifetime = of(limits.rmAfter.default) ?: choices(limits).first()
}
