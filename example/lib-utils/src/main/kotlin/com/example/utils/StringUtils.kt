package com.example.utils

object StringUtils {

    fun capitalize(input: String): String {
        return input.replaceFirstChar { it.uppercase() }
    }

    fun toSlug(input: String): String {
        return input.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
    }

    fun truncate(input: String, maxLength: Int, suffix: String = "..."): String {
        return if (input.length <= maxLength) {
            input
        } else {
            input.take(maxLength - suffix.length) + suffix
        }
    }

    fun isValidEmail(email: String): Boolean {
        val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        return emailRegex.matches(email)
    }

    fun reverse(input: String): String {
        return input.reversed()
    }
}
