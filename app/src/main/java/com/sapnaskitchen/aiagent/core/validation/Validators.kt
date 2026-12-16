package com.sapnaskitchen.aiagent.core.validation

/** Result of validating a single field. [warning] never blocks saving; [error] does. */
data class FieldValidation(val error: String? = null, val warning: String? = null) {
    val isValid: Boolean get() = error == null

    companion object {
        val Ok = FieldValidation()
        fun error(message: String) = FieldValidation(error = message)
    }
}

object PhoneValidator {
    /**
     * Normalises an Indian mobile number to E.164 ("+91XXXXXXXXXX").
     * Accepts spaces, dashes, a leading 0, "91" or "+91". Returns null when invalid.
     */
    fun normalizeIndianMobile(input: String): String? {
        val digits = input.filter { it.isDigit() }
        val national = when {
            digits.length == 10 -> digits
            digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            else -> return null
        }
        if (national.first() !in '6'..'9') return null
        return "+91$national"
    }

    fun validate(input: String, required: Boolean): FieldValidation {
        if (input.isBlank()) return if (required) FieldValidation.error("Mobile number is required") else FieldValidation.Ok
        return if (normalizeIndianMobile(input) == null)
            FieldValidation.error("Enter a valid 10-digit Indian mobile number")
        else FieldValidation.Ok
    }

    /** "+918866021829" -> "+91 88660 21829" */
    fun display(e164: String): String {
        val n = normalizeIndianMobile(e164) ?: return e164
        val national = n.removePrefix("+91")
        return "+91 ${national.substring(0, 5)} ${national.substring(5)}"
    }
}

object SecretValidator {
    private const val MIN_LENGTH = 20

    fun validateGeneric(secret: String, label: String = "Key"): FieldValidation {
        val trimmed = secret.trim()
        return when {
            trimmed.isEmpty() -> FieldValidation.error("$label is required")
            trimmed.any { it.isWhitespace() } -> FieldValidation.error("$label must not contain spaces")
            trimmed.length < MIN_LENGTH -> FieldValidation.error("$label looks too short")
            else -> FieldValidation.Ok
        }
    }

    fun validateOpenAiKey(key: String): FieldValidation {
        val base = validateGeneric(key, "API key")
        if (!base.isValid) return base
        return if (!key.trim().startsWith("sk-"))
            FieldValidation.error("OpenAI API keys start with \"sk-\"")
        else FieldValidation.Ok
    }

    /** Google AI Studio keys look like "AIza" + 35 characters or newer "AQ." keys. */
    fun validateGeminiKey(key: String): FieldValidation {
        val base = validateGeneric(key, "API key")
        if (!base.isValid) return base
        val trimmed = key.trim()
        val validPrefix = trimmed.startsWith("AIza") || trimmed.startsWith("AQ.")
        return if (!validPrefix || trimmed.length < 30)
            FieldValidation.error("Gemini API keys from Google AI Studio start with \"AIza\" or \"AQ.\"")
        else FieldValidation.Ok
    }

    fun validateGoogleMapsKey(key: String): FieldValidation {
        val base = validateGeneric(key, "API key")
        if (!base.isValid) return base
        return if (!key.trim().startsWith("AIza"))
            FieldValidation(warning = "Google API keys usually start with \"AIza\". Double-check before testing.")
        else FieldValidation.Ok
    }

    /** Masks a secret for display: shows only the last 4 characters. */
    fun mask(secret: String): String =
        if (secret.length <= 8) "••••" else "••••••••" + secret.takeLast(4)
}

object TextValidator {
    fun address(input: String, required: Boolean = true): FieldValidation = when {
        input.isBlank() && required -> FieldValidation.error("Address is required")
        input.isNotBlank() && input.trim().length < 10 -> FieldValidation.error("Enter the complete address")
        else -> FieldValidation.Ok
    }

    fun required(input: String, label: String): FieldValidation =
        if (input.isBlank()) FieldValidation.error("$label is required") else FieldValidation.Ok

    fun intInRange(input: String, min: Int, max: Int, label: String): FieldValidation {
        val v = input.trim().toIntOrNull() ?: return FieldValidation.error("$label must be a number")
        return if (v !in min..max) FieldValidation.error("$label must be between $min and $max") else FieldValidation.Ok
    }

    fun optionalDoubleInRange(input: String, min: Double, max: Double, label: String): FieldValidation {
        if (input.isBlank()) return FieldValidation.Ok
        val v = input.trim().toDoubleOrNull() ?: return FieldValidation.error("$label must be a number")
        return if (v < min || v > max) FieldValidation.error("$label must be between $min and $max") else FieldValidation.Ok
    }
}

object CoordinateValidator {
    fun latitude(input: String) = TextValidator.optionalDoubleInRange(input, -90.0, 90.0, "Latitude")
    fun longitude(input: String) = TextValidator.optionalDoubleInRange(input, -180.0, 180.0, "Longitude")

    /** Both or neither must be provided. */
    fun pair(lat: String, lng: String): FieldValidation =
        if (lat.isBlank() != lng.isBlank()) FieldValidation.error("Enter both latitude and longitude, or neither")
        else FieldValidation.Ok
}

object UrlValidator {
    fun httpsUrl(input: String): FieldValidation {
        val v = input.trim()
        return when {
            v.isEmpty() -> FieldValidation.error("URL is required")
            !v.startsWith("https://") -> FieldValidation.error("URL must start with https://")
            v.length < 12 || v.contains(' ') -> FieldValidation.error("Enter a valid URL")
            else -> FieldValidation.Ok
        }
    }
}
