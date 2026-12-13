package com.studybuddy.app.filter

import com.studybuddy.app.data.db.AllowedContactEntity

object ContactMatcher {
    fun normalizeNumber(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun normalizeName(raw: String): String {
        return raw
            .replace(Regex("\\s*\\(\\d+\\s+messages?\\)\\s*$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*:\\s*.*$"), "")
            .trim()
            .lowercase()
    }

    fun buildContactKey(name: String, phone: String): String {
        val num = normalizeNumber(phone)
        return if (num.isNotEmpty()) "num:$num" else "name:${normalizeName(name)}"
    }

    fun findMatch(
        allowedContacts: List<AllowedContactEntity>,
        title: String,
        sender: String
    ): AllowedContactEntity? {
        val candidates = listOf(sender, title).filter { it.isNotBlank() }
        if (candidates.isEmpty()) return null

        for (candidate in candidates) {
            val candName = normalizeName(candidate)
            val candNum = normalizeNumber(candidate)

            for (contact in allowedContacts) {
                val allowedName = normalizeName(contact.displayName)
                val allowedNum = normalizeNumber(contact.phoneNumber)

                if (candName.isNotEmpty() && allowedName.isNotEmpty() &&
                    (candName == allowedName || candName.startsWith("$allowedName ") || candName.contains(allowedName))
                ) {
                    return contact
                }
                if (candNum.length >= 6 && allowedNum.length >= 6 && candNum == allowedNum) {
                    return contact
                }
            }
        }
        return null
    }
}
