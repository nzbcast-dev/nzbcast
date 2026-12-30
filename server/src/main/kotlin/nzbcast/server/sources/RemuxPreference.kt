package nzbcast.server.sources

/** REMUX preference when ranking releases (NZBCAST_REMUX_PREFERENCE). */
enum class RemuxPreference(
    val code: String,
    val label: String,
) {
    ANY(
        code = "",
        label = "No preference",
    ),
    PREFER(
        code = "prefer",
        label = "Prefer REMUX",
    ),
    AVOID(
        code = "avoid",
        label = "Avoid REMUX",
    ),
    ;

    fun rank(isRemux: Boolean): Int = when (this) {
        ANY -> 0
        PREFER -> if (isRemux) 0 else 1
        AVOID -> if (isRemux) 1 else 0
    }

    companion object {
        val DEFAULT: RemuxPreference = ANY

        fun fromCode(value: String?): RemuxPreference? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.code == normalized }
        }

        /** [DEFAULT] when the setting is blank or unknown. */
        fun fromSetting(value: String?): RemuxPreference = fromCode(value) ?: DEFAULT
    }
}
