package nzbcast.server.settings

import nzbcast.server.logs.redacted
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

internal const val REDACTED_SECRET_MASK = "***"

internal fun String.sanitizeSecrets(vararg secrets: String?): String {
    var sanitized = clean().redacted()
    for (secret in secrets) {
        val trimmed = secret?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        sanitized = sanitized.replace(
            oldValue = trimmed,
            newValue = REDACTED_SECRET_MASK,
        )
        val encoded = URLEncoder.encode(
            trimmed,
            StandardCharsets.UTF_8,
        )
        if (encoded.isNotEmpty()) {
            sanitized = sanitized.replace(
                oldValue = encoded,
                newValue = REDACTED_SECRET_MASK,
            )
        }
    }
    return sanitized
}

/**
 * Resolves a secret bound to a target host or URL: returns null when [cleared], the cleaned [typed] value when
 * non-blank, or the cleaned [savedSecret] only when [submittedTarget] matches [savedTarget] so a saved secret is
 * never sent to another server.
 */
internal fun resolveTargetBoundSecret(
    typed: String?,
    cleared: Boolean = false,
    submittedTarget: String,
    savedTarget: String?,
    savedSecret: String?,
): String? {
    if (cleared) return null
    val cleanTyped = typed?.clean()?.takeIf { it.isNotEmpty() }
    if (cleanTyped != null) return cleanTyped
    val normalizedSavedTarget = savedTarget?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (submittedTarget.trim() != normalizedSavedTarget) return null
    return savedSecret?.clean()?.takeIf { it.isNotEmpty() }
}
