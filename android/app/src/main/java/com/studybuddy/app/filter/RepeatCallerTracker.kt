package com.studybuddy.app.filter

/**
 * Pure 3-minute sliding window tracker for repeat-caller bypass.
 * If any caller calls at least twice within 3 minutes (180,000 ms),
 * the call is treated as urgent even when the caller is not whitelisted.
 */
class RepeatCallerTracker(
    private val windowMs: Long = 3 * 60 * 1000L
) {
    private val history = HashMap<String, MutableList<Long>>()

    @Synchronized
    fun recordAndCheckUrgent(callerIdentifier: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = normalizeCallerKey(callerIdentifier)
        if (key.isEmpty()) return false

        val timestamps = history.getOrPut(key) { mutableListOf() }
        timestamps.removeAll { nowMs - it > windowMs }
        // Deduplicate rapid duplicate notifications from the same ring event (< 5 seconds apart)
        val isDuplicateRingEvent = timestamps.any { nowMs - it < 5_000L }
        if (!isDuplicateRingEvent) {
            timestamps.add(nowMs)
        }
        return timestamps.size >= 2
    }

    @Synchronized
    fun clear() {
        history.clear()
    }

    private fun normalizeCallerKey(raw: String): String {
        val digits = ContactMatcher.normalizeNumber(raw)
        return if (digits.length >= 6) "num:$digits" else "name:${ContactMatcher.normalizeName(raw)}"
    }
}
