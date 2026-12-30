package nzbcast.server.sources

/**
 * Dynamic range preference when ranking releases (NZBCAST_HDR_PREFERENCE).
 * [AVOID_DV] only demotes Dolby Vision-only releases; hybrid DV + HDR10 releases fall back to HDR10 cleanly.
 */
enum class HdrPreference(
    val code: String,
    val label: String,
) {
    ANY(
        code = "",
        label = "No preference",
    ),
    PREFER_HDR(
        code = "prefer_hdr",
        label = "Prefer HDR",
    ),
    PREFER_DV(
        code = "prefer_dv",
        label = "Prefer Dolby Vision",
    ),
    AVOID_DV(
        code = "avoid_dv",
        label = "Avoid Dolby Vision-only",
    ),
    PREFER_SDR(
        code = "prefer_sdr",
        label = "Prefer SDR",
    ),
    ;

    fun rank(
        isDolbyVision: Boolean,
        isHdr: Boolean,
    ): Int = when (this) {
        ANY -> 0
        PREFER_HDR -> when {
            isHdr -> 0
            isDolbyVision -> 1
            else -> 2
        }
        PREFER_DV -> when {
            isDolbyVision -> 0
            isHdr -> 1
            else -> 2
        }
        AVOID_DV -> if (isDolbyVision && !isHdr) 1 else 0
        PREFER_SDR -> if (!isHdr && !isDolbyVision) 0 else 1
    }

    companion object {
        val DEFAULT: HdrPreference = ANY

        fun fromCode(value: String?): HdrPreference? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.code == normalized }
        }

        /** [DEFAULT] when the setting is blank or unknown. */
        fun fromSetting(value: String?): HdrPreference = fromCode(value) ?: DEFAULT
    }
}
