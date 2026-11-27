package com.example.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.domain.model.RequestContactPreferences
import java.net.URI

sealed class ContactLaunchResult {
    data object Launched : ContactLaunchResult()
    data class FallbackNeeded(
        val userMessage: String,
        val copyableValue: String
    ) : ContactLaunchResult()
}

/**
 * Pure validation, URL construction, and safe Android external Intent launcher
 * for Shyaam's Contact & Assistance Connection workflow.
 *
 * Strictly enforces:
 * - WhatsApp international number validation (+<country><digits>) and wa.me/<digits> (no +, no prefilled text)
 * - Email validation and ACTION_SENDTO mailto:<email> (blank subject and blank body)
 * - Instagram & Facebook HTTPS domain-allowlisted profile URLs (blocks javascript:, data:, vbscript:, non-platform hosts)
 * - At least one primary contact method (WhatsApp OR Alternative email); social profiles alone are never sufficient
 */
object ContactActionHelper {

    private val WHATSAPP_ALLOWED_CHARS = Regex("^[+\\d\\s\\-().]+$")
    private val WHATSAPP_DIGITS = Regex("^[1-9][0-9]{6,14}$")
    private val EMAIL_REGEX = Regex(
        "^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$",
        RegexOption.IGNORE_CASE
    )
    private val INSTAGRAM_USERNAME_REGEX = Regex("^(?!.*\\.\\.)(?!\\.)(?!.*\\.$)[A-Za-z0-9._]{1,30}$")
    private val FACEBOOK_SEGMENT_REGEX = Regex("^[A-Za-z0-9.\\-_]{2,100}$")
    private val FACEBOOK_NUMERIC_ID = Regex("^[0-9]{5,25}$")

    private val RESERVED_INSTAGRAM_SEGMENTS = setOf(
        "p", "reel", "reels", "stories", "explore", "accounts",
        "direct", "tv", "about", "legal", "privacy", "developer", "api"
    )

    private val BLOCKED_FACEBOOK_SEGMENTS = setOf(
        "sharer.php", "share.php", "sharer", "login", "login.php",
        "dialog", "plugins", "tr", "ajax", "r.php", "recover",
        "help", "policies", "privacy", "settings"
    )

    private val ALLOWED_INSTAGRAM_HOSTS = setOf("instagram.com", "www.instagram.com", "m.instagram.com")
    private val ALLOWED_FACEBOOK_HOSTS = setOf(
        "facebook.com", "www.facebook.com", "m.facebook.com",
        "mbasic.facebook.com", "fb.com", "www.fb.com"
    )

    fun normalizeWhatsAppNumber(raw: String?): Result<String?> {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return Result.success(null)

        if (!WHATSAPP_ALLOWED_CHARS.matches(value)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid WhatsApp number with international country code (e.g. +91 9876543210).")
            )
        }

        var normalized = value.replace(Regex("[\\s\\-().]"), "")
        if (normalized.startsWith("00")) {
            normalized = "+${normalized.substring(2)}"
        }

        if (!normalized.startsWith("+")) {
            return Result.failure(
                IllegalArgumentException("Include the international country code starting with + (e.g. +91 9876543210).")
            )
        }

        val digits = normalized.substring(1)
        if (!WHATSAPP_DIGITS.matches(digits)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid international WhatsApp number (7 to 15 digits including country code).")
            )
        }

        return Result.success("+$digits")
    }

    /**
     * Generates an official WhatsApp Click-to-Chat URL: https://wa.me/<international_digits>
     * Strictly removes '+', spaces, hyphens, and brackets, and NEVER appends a prefilled message.
     */
    fun buildWhatsAppClickToChatUrl(internationalNumber: String?): String? {
        val normalized = normalizeWhatsAppNumber(internationalNumber).getOrNull() ?: return null
        val digits = normalized.removePrefix("+")
        return "https://wa.me/$digits"
    }

    fun normalizeAlternativeEmail(raw: String?): Result<String?> {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return Result.success(null)

        val lower = value.lowercase()
        if (lower.length > 254 || !EMAIL_REGEX.matches(lower)) {
            return Result.failure(IllegalArgumentException("Enter a valid alternative email address."))
        }
        return Result.success(lower)
    }

    /**
     * Generates a strict mailto:<email> URI string with recipient only (subject and body blank).
     */
    fun buildMailtoUriString(email: String?): String? {
        val normalized = normalizeAlternativeEmail(email).getOrNull() ?: return null
        return "mailto:$normalized"
    }

    fun normalizeInstagramProfile(raw: String?): Result<String?> {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return Result.success(null)

        val lower = value.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:")) {
            return Result.failure(IllegalArgumentException("Enter a valid Instagram username or instagram.com profile URL."))
        }

        val username: String
        if (lower.contains("instagram.com")) {
            val withScheme = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(value)) {
                value
            } else {
                "https://$value"
            }
            val parsed = runCatching { URI(withScheme) }.getOrNull()
                ?: return Result.failure(IllegalArgumentException("Enter a valid Instagram username or instagram.com profile URL."))

            val scheme = parsed.scheme?.lowercase().orEmpty()
            if (scheme != "https" && scheme != "http") {
                return Result.failure(IllegalArgumentException("Instagram profile URL must use HTTPS."))
            }
            if (!parsed.userInfo.isNullOrEmpty()) {
                return Result.failure(IllegalArgumentException("Instagram profile URL is invalid."))
            }
            val host = parsed.host?.lowercase().orEmpty()
            if (host !in ALLOWED_INSTAGRAM_HOSTS) {
                return Result.failure(IllegalArgumentException("Instagram link must point to instagram.com."))
            }
            val segments = parsed.path.orEmpty().split("/").filter { it.isNotBlank() }
            if (segments.size != 1) {
                return Result.failure(IllegalArgumentException("Provide a direct Instagram profile URL (e.g. https://instagram.com/username)."))
            }
            username = segments[0]
        } else {
            if (value.contains("/") || value.contains(":") || value.any { it.isWhitespace() }) {
                return Result.failure(IllegalArgumentException("Enter a valid Instagram username or instagram.com profile URL."))
            }
            username = value.removePrefix("@")
        }

        if (!INSTAGRAM_USERNAME_REGEX.matches(username) || username.lowercase() in RESERVED_INSTAGRAM_SEGMENTS) {
            return Result.failure(IllegalArgumentException("Enter a valid Instagram username (letters, numbers, periods, or underscores)."))
        }

        return Result.success("https://instagram.com/$username")
    }

    fun normalizeFacebookProfile(raw: String?): Result<String?> {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return Result.success(null)

        val lower = value.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") || lower.startsWith("vbscript:")) {
            return Result.failure(IllegalArgumentException("Enter a valid Facebook profile URL (e.g. https://facebook.com/your.profile)."))
        }

        val withScheme = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(value)) {
            value
        } else {
            "https://$value"
        }
        val parsed = runCatching { URI(withScheme) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Enter a valid Facebook profile URL (e.g. https://facebook.com/your.profile)."))

        val scheme = parsed.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") {
            return Result.failure(IllegalArgumentException("Facebook profile URL must use HTTPS."))
        }
        if (!parsed.userInfo.isNullOrEmpty()) {
            return Result.failure(IllegalArgumentException("Facebook profile URL is invalid."))
        }
        val host = parsed.host?.lowercase().orEmpty()
        if (host !in ALLOWED_FACEBOOK_HOSTS) {
            return Result.failure(IllegalArgumentException("Facebook link must point to facebook.com."))
        }

        val segments = parsed.path.orEmpty().split("/").filter { it.isNotBlank() }
        if (segments.isEmpty()) {
            return Result.failure(IllegalArgumentException("Enter a direct Facebook profile URL, not just the homepage."))
        }

        val first = segments[0].lowercase()
        if (first == "profile.php") {
            val id = parseQueryParam(parsed.rawQuery, "id")
            if (id == null || !FACEBOOK_NUMERIC_ID.matches(id)) {
                return Result.failure(IllegalArgumentException("Facebook profile.php URL must include a valid numeric profile id."))
            }
            return Result.success("https://facebook.com/profile.php?id=$id")
        }

        if (first == "people" && segments.size >= 3 && FACEBOOK_NUMERIC_ID.matches(segments[2])) {
            return Result.success("https://facebook.com/profile.php?id=${segments[2]}")
        }

        if (segments.size != 1 || first in BLOCKED_FACEBOOK_SEGMENTS || !FACEBOOK_SEGMENT_REGEX.matches(segments[0])) {
            return Result.failure(IllegalArgumentException("Enter a valid Facebook profile URL (e.g. https://facebook.com/your.profile)."))
        }

        return Result.success("https://facebook.com/${segments[0]}")
    }

    /**
     * Validates all four Preferred Contact Details fields and enforces that
     * at least one primary method (WhatsApp OR Alternative email) is provided.
     */
    fun validatePreferredContactDetails(
        whatsappRaw: String?,
        alternativeEmailRaw: String?,
        instagramRaw: String?,
        facebookRaw: String?
    ): Result<RequestContactPreferences> {
        val wa = normalizeWhatsAppNumber(whatsappRaw).getOrElse { return Result.failure(it) }
        val email = normalizeAlternativeEmail(alternativeEmailRaw).getOrElse { return Result.failure(it) }
        val instagram = normalizeInstagramProfile(instagramRaw).getOrElse { return Result.failure(it) }
        val facebook = normalizeFacebookProfile(facebookRaw).getOrElse { return Result.failure(it) }

        if (wa == null && email == null) {
            return Result.failure(
                IllegalArgumentException(
                    "Please enter at least one primary contact method: WhatsApp number or alternative email. Social profiles alone are not sufficient."
                )
            )
        }

        return Result.success(
            RequestContactPreferences(
                whatsappNumber = wa,
                alternativeEmail = email,
                instagramUrl = instagram,
                facebookUrl = facebook
            )
        )
    }

    fun openWhatsAppChat(
        context: Context,
        internationalNumber: String?,
        prebuiltUrl: String? = null
    ): ContactLaunchResult {
        val safeUrl = buildWhatsAppClickToChatUrl(internationalNumber)
            ?: prebuiltUrl?.takeIf { it.startsWith("https://wa.me/") && !it.contains("?") && !it.contains("+") }
            ?: return ContactLaunchResult.FallbackNeeded(
                userMessage = "WhatsApp link is unavailable. Please copy the number manually.",
                copyableValue = internationalNumber.orEmpty()
            )

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ContactLaunchResult.Launched
        } catch (_: ActivityNotFoundException) {
            ContactLaunchResult.FallbackNeeded(
                userMessage = "WhatsApp or a web browser is unavailable on this device. You can copy the number to reach out externally.",
                copyableValue = internationalNumber ?: safeUrl
            )
        } catch (_: Exception) {
            ContactLaunchResult.FallbackNeeded(
                userMessage = "Could not launch WhatsApp automatically. You can copy the number below.",
                copyableValue = internationalNumber ?: safeUrl
            )
        }
    }

    fun openEmailComposer(context: Context, email: String): ContactLaunchResult {
        val mailto = buildMailtoUriString(email)
            ?: return ContactLaunchResult.FallbackNeeded(
                userMessage = "Email address is invalid.",
                copyableValue = email
            )

        // Strictly ACTION_SENDTO with mailto:<email> (recipient only; subject and body intentionally blank)
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse(mailto)
        }
        val chooser = Intent.createChooser(intent, "Compose Email").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            val pm = context.packageManager
            if (intent.resolveActivity(pm) != null) {
                context.startActivity(chooser)
                ContactLaunchResult.Launched
            } else {
                // Attempt direct startActivity as fallback on devices with restricted package visibility
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                ContactLaunchResult.Launched
            }
        } catch (_: ActivityNotFoundException) {
            ContactLaunchResult.FallbackNeeded(
                userMessage = "No email app is configured on this device. Email address copied so you can compose manually.",
                copyableValue = email.trim().lowercase()
            )
        } catch (_: Exception) {
            ContactLaunchResult.FallbackNeeded(
                userMessage = "Unable to open an email app. Email address copied for manual use.",
                copyableValue = email.trim().lowercase()
            )
        }
    }

    fun openValidatedExternalProfile(
        context: Context,
        rawUrl: String,
        platform: String
    ): ContactLaunchResult {
        val normalizedUrl = when (platform.uppercase()) {
            "INSTAGRAM" -> normalizeInstagramProfile(rawUrl).getOrNull()
            "FACEBOOK" -> normalizeFacebookProfile(rawUrl).getOrNull()
            else -> null
        } ?: return ContactLaunchResult.FallbackNeeded(
            userMessage = "This $platform profile link could not be validated.",
            copyableValue = rawUrl
        )

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ContactLaunchResult.Launched
        } catch (_: ActivityNotFoundException) {
            ContactLaunchResult.FallbackNeeded(
                userMessage = "No app or browser is available to open $platform. Link copied.",
                copyableValue = normalizedUrl
            )
        } catch (_: Exception) {
            ContactLaunchResult.FallbackNeeded(
                userMessage = "Could not open $platform link automatically. Link copied.",
                copyableValue = normalizedUrl
            )
        }
    }

    private fun parseQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        return rawQuery.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else pair.substring(0, idx) to pair.substring(idx + 1)
            }
            .firstOrNull { (k, _) -> k.equals(key, ignoreCase = true) }
            ?.second
            ?.trim()
    }
}
