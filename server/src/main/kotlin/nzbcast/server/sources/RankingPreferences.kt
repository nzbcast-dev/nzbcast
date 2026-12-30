package nzbcast.server.sources

private const val BYTES_PER_GB = 1_000_000_000L

/**
 * Release ranking controls configured on the Playback tab. [blockedGroups] are excluded from results; [maxSizeGb] and
 * [maxAgeDays] soft-demote releases over the cap within the same resolution rank so playback still works when nothing
 * smaller or newer exists. [maxSizeGb] is measured in decimal GB (10^9 bytes) to match displayed source sizes.
 * [preferredGroups] and [blockedGroups] hold lowercase group names (see [parseGroupList]).
 */
data class RankingPreferences(
    val maxQuality: MaxQuality = MaxQuality.DEFAULT,
    val hdr: HdrPreference = HdrPreference.DEFAULT,
    val remux: RemuxPreference = RemuxPreference.DEFAULT,
    val codec: CodecPreference = CodecPreference.DEFAULT,
    val maxSizeGb: Int? = null,
    val maxAgeDays: Int? = null,
    val preferredGroups: List<String> = emptyList(),
    val blockedGroups: Set<String> = emptySet(),
) {
    private val maxSizeBytes: Long? = maxSizeGb?.toLong()?.times(BYTES_PER_GB)

    fun isBlocked(releaseGroup: String?): Boolean =
        releaseGroup != null && releaseGroup.lowercase() in blockedGroups

    fun exceedsMaxSize(sizeBytes: Long): Boolean {
        val limit = maxSizeBytes ?: return false
        return sizeBytes > limit
    }

    fun exceedsMaxAge(ageDays: Int?): Boolean {
        val limit = maxAgeDays ?: return false
        return ageDays != null && ageDays > limit
    }

    /** Position in [preferredGroups] (0 = highest priority), or [preferredGroups].size when not listed. */
    fun preferredGroupRank(releaseGroup: String?): Int {
        if (preferredGroups.isEmpty()) return 0
        val normalized = releaseGroup?.lowercase() ?: return preferredGroups.size
        val index = preferredGroups.indexOf(normalized)
        return if (index >= 0) index else preferredGroups.size
    }

    companion object {
        val DEFAULT: RankingPreferences = RankingPreferences()

        /**
         * Parses a comma-separated list of release group names into lowercase, preserving spaces inside names like
         * "Group One" and stripping optional surrounding brackets like "[Group One]".
         */
        fun parseGroupList(raw: String?): List<String> = raw
            .orEmpty()
            .split(',')
            .map {
                it.trim()
                    .removeSurrounding(
                        prefix = "[",
                        suffix = "]",
                    )
                    .trim()
                    .lowercase()
            }
            .filter { it.isNotEmpty() }
            .distinct()
    }
}
