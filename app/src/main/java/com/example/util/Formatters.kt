package com.example.util

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val inrLocale = Locale("en", "IN")
    private val currencyFormat = NumberFormat.getCurrencyInstance(inrLocale).apply {
        maximumFractionDigits = 0
    }
    private val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.ENGLISH)
    private val dateTimeFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)

    fun formatInr(amount: Double): String {
        return try {
            currencyFormat.format(amount).replace("INR", "₹").trim()
        } catch (_: Exception) {
            "₹" + String.format(Locale.ENGLISH, "%,.0f", amount)
        }
    }

    fun formatDate(timestampMs: Long): String {
        return if (timestampMs <= 0L) "N/A" else dateFormat.format(Date(timestampMs))
    }

    fun formatDateTime(timestampMs: Long): String {
        return if (timestampMs <= 0L) "N/A" else dateTimeFormat.format(Date(timestampMs))
    }

    fun formatPhone(phone: String): String {
        val cleaned = phone.replace(Regex("[^0-9]"), "")
        return if (cleaned.length == 10) {
            "+91 ${cleaned.substring(0, 5)} ${cleaned.substring(5)}"
        } else if (cleaned.length == 12 && cleaned.startsWith("91")) {
            "+91 ${cleaned.substring(2, 7)} ${cleaned.substring(7)}"
        } else {
            phone
        }
    }

    fun maskContact(phoneOrEmail: String): String {
        return if (phoneOrEmail.contains("@")) {
            val parts = phoneOrEmail.split("@")
            val name = parts[0]
            val maskedName = if (name.length > 2) name.take(2) + "***" else "***"
            "$maskedName@${parts.getOrElse(1) { "domain.com" }}"
        } else {
            val cleaned = phoneOrEmail.replace(Regex("[^0-9]"), "")
            if (cleaned.length >= 10) {
                "+91 ••••• ••" + cleaned.takeLast(3)
            } else {
                "••••••••••"
            }
        }
    }
}
