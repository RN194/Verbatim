package app.verbatim.ui.components

/** h:mm:ss for an hour or more, otherwise m:ss. */
fun formatDuration(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0) / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    val ss = s.toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
}

/** Coarse "5h 12m" / "42m" text. */
fun formatHoursMinutes(ms: Long): String {
    val totalMinutes = ms.coerceAtLeast(0) / 60_000
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
}
