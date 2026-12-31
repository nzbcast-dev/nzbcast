package nzbcast.server.settings.form

import io.ktor.http.Parameters
import nzbcast.server.UserAgentSettings
import nzbcast.server.catalog.Region
import nzbcast.server.settings.ALWAYS_SUBTITLE_MODE
import nzbcast.server.settings.INDEXERS_ERROR_FIELD
import nzbcast.server.settings.KEY_NZBCAST_BLOCKED_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_CODEC_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_HDR_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_HOSTNAMES
import nzbcast.server.settings.KEY_NZBCAST_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_MAX_AGE_DAYS
import nzbcast.server.settings.KEY_NZBCAST_MAX_QUALITY
import nzbcast.server.settings.KEY_NZBCAST_MAX_SIZE_GB
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD_CONFIRM
import nzbcast.server.settings.KEY_NZBCAST_PREFERRED_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_REGION
import nzbcast.server.settings.KEY_NZBCAST_REMUX_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_SERVER_NAME
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLES
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLE_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_TRENDING_SOURCES
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.KEY_USENET_CONNECTIONS
import nzbcast.server.settings.KEY_USENET_HOST
import nzbcast.server.settings.KEY_USENET_PASS
import nzbcast.server.settings.KEY_USENET_PORT
import nzbcast.server.settings.KEY_USENET_USER
import nzbcast.server.settings.MAX_AGE_CAP_DAYS
import nzbcast.server.settings.MAX_BLOCK_QUOTA_GB
import nzbcast.server.settings.MAX_CONNECTIONS
import nzbcast.server.settings.MAX_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MAX_PORT
import nzbcast.server.settings.MAX_SIZE_CAP_GB
import nzbcast.server.settings.MIN_AGE_CAP_DAYS
import nzbcast.server.settings.MIN_BLOCK_QUOTA_GB
import nzbcast.server.settings.MIN_CONNECTIONS
import nzbcast.server.settings.MIN_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MIN_PORT
import nzbcast.server.settings.MIN_SIZE_CAP_GB
import nzbcast.server.settings.LABEL_INDEXER_GRAB_USER_AGENT
import nzbcast.server.settings.LABEL_INDEXER_QUERY_USER_AGENT
import nzbcast.server.settings.TuningSetting
import nzbcast.server.settings.UserAgentSetting
import nzbcast.server.settings.SUFFIX_API_KEY
import nzbcast.server.settings.SUFFIX_CONNECTIONS
import nzbcast.server.settings.SUFFIX_GRAB_USER_AGENT
import nzbcast.server.settings.SUFFIX_HOST
import nzbcast.server.settings.SUFFIX_NAME
import nzbcast.server.settings.SUFFIX_PASS
import nzbcast.server.settings.SUFFIX_PORT
import nzbcast.server.settings.SUFFIX_QUERY_USER_AGENT
import nzbcast.server.settings.SUFFIX_QUOTA_GB
import nzbcast.server.settings.SUFFIX_TIMEOUT
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.SUFFIX_USER
import nzbcast.server.settings.blockPrefix
import nzbcast.server.settings.hasControlCharacters
import nzbcast.server.settings.hasLineBreak
import nzbcast.server.settings.indexerKey
import nzbcast.server.settings.indexerPrefix
import nzbcast.server.settings.page.SettingsSection
import nzbcast.server.settings.resolveTargetBoundSecret
import nzbcast.server.settings.trendingSourcesOrNull
import nzbcast.server.sources.CodecPreference
import nzbcast.server.sources.HdrPreference
import nzbcast.server.sources.Language
import nzbcast.server.sources.MaxQuality
import nzbcast.server.sources.RemuxPreference
import kotlin.collections.forEach
import kotlin.collections.plusAssign

/** Validates submitted settings forms and delegates parsing and server.env mapping to focused helpers. */
internal object SettingsValidator {
    fun validate(
        form: Parameters,
        saved: Map<String, String>,
    ): SettingsValidationResult {
        val errors = mutableListOf<FieldError>()
        val indexers = parseIndexerRows(form)
        val blocks = parseBlockRows(form)

        validateCatalogAndLanguages(
            form = form,
            saved = saved,
            errors = errors,
        )
        validateReleaseRanking(
            form = form,
            errors = errors,
        )
        validatePlaybackTuning(
            form = form,
            errors = errors,
        )
        validateIndexers(
            rows = indexers,
            saved = saved,
            errors = errors,
        )
        validatePrimaryUsenet(
            form = form,
            errors = errors,
        )
        blocks.forEach { row ->
            validateBlockRow(
                row = row,
                errors = errors,
            )
        }
        validateAccess(
            form = form,
            errors = errors,
        )

        return SettingsValidationResult(
            errors = errors,
            indexers = indexers,
            blocks = blocks,
        )
    }

    fun applySettingsForm(
        form: Parameters,
        saved: Map<String, String>,
    ): Map<String, String> = applySettingsFormValues(
        form = form,
        saved = saved,
    )

    fun indexerRowsFromEnvironment(values: Map<String, String>): List<IndexerFormRow> =
        nzbcast.server.settings.form.indexerRowsFromEnvironment(values)

    fun blockRowsFromEnvironment(values: Map<String, String>): List<BlockFormRow> =
        nzbcast.server.settings.form.blockRowsFromEnvironment(values)

    fun parseIndexerRows(form: Parameters): List<IndexerFormRow> =
        nzbcast.server.settings.form.parseIndexerRows(form)

    fun parseBlockRows(form: Parameters): List<BlockFormRow> =
        nzbcast.server.settings.form.parseBlockRows(form)

    private fun validateCatalogAndLanguages(
        form: Parameters,
        saved: Map<String, String>,
        errors: MutableList<FieldError>,
    ) {
        validateTmdbToken(
            rawToken = form[KEY_TMDB_READ_TOKEN],
            saved = saved,
            errors = errors,
        )
        if (form[KEY_OMDB_API_KEY].hasLineBreak()) {
            errors += FieldError(
                field = KEY_OMDB_API_KEY,
                section = SettingsSection.CATALOG,
                message = "OMDb API key must not contain line breaks.",
            )
        }
        validateLanguageField(
            rawValue = form[KEY_NZBCAST_LANGUAGE],
            field = KEY_NZBCAST_LANGUAGE,
            label = "Audio language",
            errorMessage = "Select a valid audio language.",
            errors = errors,
        )
        validateLanguageField(
            rawValue = form[KEY_NZBCAST_SUBTITLE_LANGUAGE],
            field = KEY_NZBCAST_SUBTITLE_LANGUAGE,
            label = "Subtitle language",
            errorMessage = "Select a valid subtitle language.",
            errors = errors,
        )
        validateSubtitleMode(
            rawMode = form[KEY_NZBCAST_SUBTITLES],
            errors = errors,
        )
        val region = form[KEY_NZBCAST_REGION].orEmpty()
        if (region.hasLineBreak() || region.isNotBlank() && Region.fromCode(region) == null) {
            errors += FieldError(
                field = KEY_NZBCAST_REGION,
                section = SettingsSection.CATALOG,
                message = "Select a valid region.",
            )
        }
        if (form.trendingSourcesOrNull()?.isEmpty() == true) {
            errors += FieldError(
                field = KEY_NZBCAST_TRENDING_SOURCES,
                section = SettingsSection.CATALOG,
                message = "Select at least one service.",
            )
        }
    }

    private fun validateTmdbToken(
        rawToken: String?,
        saved: Map<String, String>,
        errors: MutableList<FieldError>,
    ) {
        if (rawToken.hasLineBreak()) {
            errors += FieldError(
                field = KEY_TMDB_READ_TOKEN,
                section = SettingsSection.CATALOG,
                message = "TMDB token must not contain line breaks.",
            )
            return
        }
        if (rawToken.isNullOrBlank() && saved[KEY_TMDB_READ_TOKEN].isNullOrBlank()) {
            errors += FieldError(
                field = KEY_TMDB_READ_TOKEN,
                section = SettingsSection.CATALOG,
                message = "TMDB read access token is required.",
            )
        }
    }

    private fun validateLanguageField(
        rawValue: String?,
        field: String,
        label: String,
        errorMessage: String,
        errors: MutableList<FieldError>,
    ) {
        if (rawValue.hasLineBreak()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.PLAYBACK,
                message = "$label must not contain line breaks.",
            )
            return
        }
        val code = rawValue?.trim().orEmpty()
        if (code.isNotEmpty() && Language.entries.none { it.code == code }) {
            errors += FieldError(
                field = field,
                section = SettingsSection.PLAYBACK,
                message = errorMessage,
            )
        }
    }

    private fun validateSubtitleMode(
        rawMode: String?,
        errors: MutableList<FieldError>,
    ) {
        if (rawMode.hasLineBreak()) {
            errors += FieldError(
                field = KEY_NZBCAST_SUBTITLES,
                section = SettingsSection.PLAYBACK,
                message = "Subtitle mode must not contain line breaks.",
            )
            return
        }
        val trimmed = rawMode?.trim().orEmpty()
        if (trimmed.isNotEmpty() && trimmed != ALWAYS_SUBTITLE_MODE) {
            errors += FieldError(
                field = KEY_NZBCAST_SUBTITLES,
                section = SettingsSection.PLAYBACK,
                message = "Select a valid subtitle mode.",
            )
        }
    }

    private fun validateReleaseRanking(
        form: Parameters,
        errors: MutableList<FieldError>,
    ) {
        validatePreferenceCode(
            rawValue = form[KEY_NZBCAST_MAX_QUALITY],
            field = KEY_NZBCAST_MAX_QUALITY,
            label = "Max video quality",
            isValid = { code -> MaxQuality.entries.any { it.code == code } },
            invalidMessage = "Select a valid max video quality.",
            errors = errors,
        )
        validatePreferenceCode(
            rawValue = form[KEY_NZBCAST_HDR_PREFERENCE],
            field = KEY_NZBCAST_HDR_PREFERENCE,
            label = "HDR preference",
            isValid = { HdrPreference.fromCode(it) != null },
            invalidMessage = "Select a valid HDR preference.",
            errors = errors,
        )
        validatePreferenceCode(
            rawValue = form[KEY_NZBCAST_REMUX_PREFERENCE],
            field = KEY_NZBCAST_REMUX_PREFERENCE,
            label = "REMUX preference",
            isValid = { RemuxPreference.fromCode(it) != null },
            invalidMessage = "Select a valid REMUX preference.",
            errors = errors,
        )
        validatePreferenceCode(
            rawValue = form[KEY_NZBCAST_CODEC_PREFERENCE],
            field = KEY_NZBCAST_CODEC_PREFERENCE,
            label = "Video codec preference",
            isValid = { CodecPreference.fromCode(it) != null },
            invalidMessage = "Select a valid video codec preference.",
            errors = errors,
        )
        validateIntRange(
            rawValue = form[KEY_NZBCAST_MAX_SIZE_GB],
            field = KEY_NZBCAST_MAX_SIZE_GB,
            section = SettingsSection.PLAYBACK,
            label = "Max release size",
            range = MIN_SIZE_CAP_GB..MAX_SIZE_CAP_GB,
            errors = errors,
        )
        validateIntRange(
            rawValue = form[KEY_NZBCAST_MAX_AGE_DAYS],
            field = KEY_NZBCAST_MAX_AGE_DAYS,
            section = SettingsSection.PLAYBACK,
            label = "Max release age",
            range = MIN_AGE_CAP_DAYS..MAX_AGE_CAP_DAYS,
            errors = errors,
        )
        validateGroupList(
            rawValue = form[KEY_NZBCAST_PREFERRED_GROUPS],
            field = KEY_NZBCAST_PREFERRED_GROUPS,
            label = "Preferred release groups",
            errors = errors,
        )
        validateGroupList(
            rawValue = form[KEY_NZBCAST_BLOCKED_GROUPS],
            field = KEY_NZBCAST_BLOCKED_GROUPS,
            label = "Blocked release groups",
            errors = errors,
        )
    }

    private fun validatePreferenceCode(
        rawValue: String?,
        field: String,
        label: String,
        isValid: (String) -> Boolean,
        invalidMessage: String,
        errors: MutableList<FieldError>,
    ) {
        if (rawValue.hasLineBreak()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.PLAYBACK,
                message = "$label must not contain line breaks.",
            )
            return
        }
        val trimmed = rawValue?.trim()?.lowercase().orEmpty()
        if (trimmed.isNotEmpty() && !isValid(trimmed)) {
            errors += FieldError(
                field = field,
                section = SettingsSection.PLAYBACK,
                message = invalidMessage,
            )
        }
    }

    private fun validateGroupList(
        rawValue: String?,
        field: String,
        label: String,
        errors: MutableList<FieldError>,
    ) {
        if (rawValue.hasLineBreak() || rawValue.hasControlCharacters()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.PLAYBACK,
                message = "$label must not contain control characters.",
            )
        }
    }

    private fun validateIndexers(
        rows: List<IndexerFormRow>,
        saved: Map<String, String>,
        errors: MutableList<FieldError>,
    ) {
        if (rows.isEmpty()) {
            errors += FieldError(
                field = INDEXERS_ERROR_FIELD,
                section = SettingsSection.INDEXERS,
                message = "At least one indexer is required.",
            )
            return
        }
        if (rows.none { it.enabled }) {
            errors += FieldError(
                field = INDEXERS_ERROR_FIELD,
                section = SettingsSection.INDEXERS,
                message = "At least one indexer must be enabled.",
            )
        }
        for (row in rows) {
            validateIndexerRow(
                row = row,
                saved = saved,
                errors = errors,
            )
        }
    }

    private fun validateIndexerRow(
        row: IndexerFormRow,
        saved: Map<String, String>,
        errors: MutableList<FieldError>,
    ) {
        val prefix = indexerPrefix(row.slot)
        if (row.name.hasLineBreak()) {
            errors += FieldError(
                field = "${prefix}${SUFFIX_NAME}",
                section = SettingsSection.INDEXERS,
                message = "Indexer name must not contain line breaks.",
            )
        }
        validateIndexerUrl(
            row = row,
            prefix = prefix,
            errors = errors,
        )
        validateIndexerApiKey(
            row = row,
            prefix = prefix,
            saved = saved,
            errors = errors,
        )
        validateIntRange(
            rawValue = row.timeout,
            field = "${prefix}${SUFFIX_TIMEOUT}",
            section = SettingsSection.INDEXERS,
            label = "Timeout",
            range = MIN_INDEXER_TIMEOUT_SECONDS..MAX_INDEXER_TIMEOUT_SECONDS,
            errors = errors,
            invalidRangeMessage =
                "Timeout must be between ${MIN_INDEXER_TIMEOUT_SECONDS} and ${MAX_INDEXER_TIMEOUT_SECONDS} seconds.",
        )
        validateUserAgent(
            rawValue = row.queryUserAgent,
            field = "${prefix}${SUFFIX_QUERY_USER_AGENT}",
            section = SettingsSection.INDEXERS,
            label = LABEL_INDEXER_QUERY_USER_AGENT,
            errors = errors,
        )
        validateUserAgent(
            rawValue = row.grabUserAgent,
            field = "${prefix}${SUFFIX_GRAB_USER_AGENT}",
            section = SettingsSection.INDEXERS,
            label = LABEL_INDEXER_GRAB_USER_AGENT,
            errors = errors,
        )
    }

    private fun validateIndexerUrl(
        row: IndexerFormRow,
        prefix: String,
        errors: MutableList<FieldError>,
    ) {
        val field = "${prefix}${SUFFIX_URL}"
        if (row.url.hasLineBreak()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.INDEXERS,
                message = "Indexer URL must not contain line breaks.",
            )
            return
        }
        val trimmedUrl = row.url.trim()
        if (trimmedUrl.isEmpty()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.INDEXERS,
                message = "Indexer URL is required.",
            )
            return
        }
        if (!trimmedUrl.isValidHttpUrl()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.INDEXERS,
                message = "Enter a valid http:// or https:// URL.",
            )
        }
    }

    private fun validateIndexerApiKey(
        row: IndexerFormRow,
        prefix: String,
        saved: Map<String, String>,
        errors: MutableList<FieldError>,
    ) {
        val field = "${prefix}${SUFFIX_API_KEY}"
        if (row.apiKey.hasLineBreak()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.INDEXERS,
                message = "API key must not contain line breaks.",
            )
            return
        }
        val trimmedUrl = row.url.trim()
        val savedKey = row.sourceSlot?.let { slot ->
            saved[
                indexerKey(
                    slot = slot,
                    suffix = SUFFIX_API_KEY,
                ),
            ]
        }
        val savedUrl = row.sourceSlot?.let { slot ->
            saved[
                indexerKey(
                    slot = slot,
                    suffix = SUFFIX_URL,
                ),
            ]?.trim()
        }
        val resolvedKey = resolveTargetBoundSecret(
            typed = row.apiKey,
            cleared = row.clearApiKey,
            submittedTarget = trimmedUrl,
            savedTarget = savedUrl,
            savedSecret = savedKey,
        )
        if (resolvedKey != null) return

        val urlChanged = !savedKey.isNullOrBlank() && savedUrl != trimmedUrl
        val message = if (urlChanged) {
            "Enter an API key for the new indexer URL."
        } else {
            "Indexer API key is required."
        }
        errors += FieldError(
            field = field,
            section = SettingsSection.INDEXERS,
            message = message,
        )
    }

    private fun validatePrimaryUsenet(
        form: Parameters,
        errors: MutableList<FieldError>,
    ) {
        validateUsenetHost(
            rawHost = form[KEY_USENET_HOST],
            field = KEY_USENET_HOST,
            requiredMessage = "Usenet host is required.",
            errors = errors,
        )
        validateIntRange(
            rawValue = form[KEY_USENET_PORT],
            field = KEY_USENET_PORT,
            section = SettingsSection.USENET,
            label = "Port",
            range = MIN_PORT..MAX_PORT,
            errors = errors,
        )
        if (form[KEY_USENET_USER].hasLineBreak()) {
            errors += FieldError(
                field = KEY_USENET_USER,
                section = SettingsSection.USENET,
                message = "Username must not contain line breaks.",
            )
        }
        if (form[KEY_USENET_PASS].hasLineBreak()) {
            errors += FieldError(
                field = KEY_USENET_PASS,
                section = SettingsSection.USENET,
                message = "Password must not contain line breaks.",
            )
        }
        validateIntRange(
            rawValue = form[KEY_USENET_CONNECTIONS],
            field = KEY_USENET_CONNECTIONS,
            section = SettingsSection.USENET,
            label = "Connections",
            range = MIN_CONNECTIONS..MAX_CONNECTIONS,
            errors = errors,
        )
    }

    private fun validateBlockRow(
        row: BlockFormRow,
        errors: MutableList<FieldError>,
    ) {
        val prefix = blockPrefix(row.slot)
        validateUsenetHost(
            rawHost = row.host,
            field = "${prefix}${SUFFIX_HOST}",
            requiredMessage = "Block server host is required.",
            errors = errors,
        )
        validateIntRange(
            rawValue = row.port,
            field = "${prefix}${SUFFIX_PORT}",
            section = SettingsSection.USENET,
            label = "Port",
            range = MIN_PORT..MAX_PORT,
            errors = errors,
        )
        if (row.username.hasLineBreak()) {
            errors += FieldError(
                field = "${prefix}${SUFFIX_USER}",
                section = SettingsSection.USENET,
                message = "Username must not contain line breaks.",
            )
        }
        if (row.password.hasLineBreak()) {
            errors += FieldError(
                field = "${prefix}${SUFFIX_PASS}",
                section = SettingsSection.USENET,
                message = "Password must not contain line breaks.",
            )
        }
        validateIntRange(
            rawValue = row.connections,
            field = "${prefix}${SUFFIX_CONNECTIONS}",
            section = SettingsSection.USENET,
            label = "Connections",
            range = MIN_CONNECTIONS..MAX_CONNECTIONS,
            errors = errors,
        )
        validateIntRange(
            rawValue = row.quotaGb,
            field = "${prefix}${SUFFIX_QUOTA_GB}",
            section = SettingsSection.USENET,
            label = "Quota (GB)",
            range = MIN_BLOCK_QUOTA_GB..MAX_BLOCK_QUOTA_GB,
            errors = errors,
        )
    }

    private fun validateUsenetHost(
        rawHost: String?,
        field: String,
        requiredMessage: String,
        errors: MutableList<FieldError>,
    ) {
        if (rawHost.hasLineBreak() || rawHost.hasControlCharacters()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.USENET,
                message = "Host must not contain control characters.",
            )
            return
        }
        if (rawHost.isNullOrBlank()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.USENET,
                message = requiredMessage,
            )
            return
        }
        if (!rawHost.trim().isValidHostOrIp()) {
            errors += FieldError(
                field = field,
                section = SettingsSection.USENET,
                message = "Enter a valid hostname or IP without a port or scheme.",
            )
        }
    }

    private fun validateAccess(
        form: Parameters,
        errors: MutableList<FieldError>,
    ) {
        val rawServerName = form[KEY_NZBCAST_SERVER_NAME]
        if (rawServerName.hasLineBreak() || rawServerName.hasControlCharacters()) {
            errors += FieldError(
                field = KEY_NZBCAST_SERVER_NAME,
                section = SettingsSection.ACCESS,
                message = "Server name must not contain control characters.",
            )
        }
        val rawPassword = form[KEY_NZBCAST_PASSWORD]
        val rawConfirm = form[KEY_NZBCAST_PASSWORD_CONFIRM]
        if (rawPassword.hasLineBreak()) {
            errors += FieldError(
                field = KEY_NZBCAST_PASSWORD,
                section = SettingsSection.ACCESS,
                message = "Password must not contain line breaks.",
            )
        }
        if (rawConfirm.hasLineBreak()) {
            errors += FieldError(
                field = KEY_NZBCAST_PASSWORD_CONFIRM,
                section = SettingsSection.ACCESS,
                message = "Password confirmation must not contain line breaks.",
            )
        }
        if (KEY_NZBCAST_PASSWORD_CONFIRM in form.names()) {
            val password = rawPassword?.trim().orEmpty()
            val confirm = rawConfirm?.trim().orEmpty()
            if ((password.isNotEmpty() || confirm.isNotEmpty()) && password != confirm) {
                errors += FieldError(
                    field = KEY_NZBCAST_PASSWORD_CONFIRM,
                    section = SettingsSection.ACCESS,
                    message = "Passwords do not match.",
                )
            }
        }
        validateHostnames(
            rawHostnames = form[KEY_NZBCAST_HOSTNAMES],
            errors = errors,
        )
        for (setting in UserAgentSetting.entries) {
            validateUserAgent(
                rawValue = form[setting.key],
                field = setting.key,
                section = SettingsSection.ACCESS,
                label = setting.label,
                errors = errors,
            )
        }
    }

    private fun validateUserAgent(
        rawValue: String?,
        field: String,
        section: SettingsSection,
        label: String,
        errors: MutableList<FieldError>,
    ) {
        val message = UserAgentSettings.validationError(
            rawValue = rawValue,
            label = label,
        ) ?: return
        errors += FieldError(
            field = field,
            section = section,
            message = message,
        )
    }

    private fun validateHostnames(
        rawHostnames: String?,
        errors: MutableList<FieldError>,
    ) {
        if (rawHostnames.hasLineBreak() || rawHostnames.hasControlCharacters()) {
            errors += FieldError(
                field = KEY_NZBCAST_HOSTNAMES,
                section = SettingsSection.ACCESS,
                message = "Hostnames must not contain control characters.",
            )
            return
        }
        if (rawHostnames.isNullOrBlank()) return
        val invalid = rawHostnames
            .split(
                ',',
                ' ',
            )
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .firstOrNull { !it.isValidHostOrIp() }
        if (invalid != null) {
            errors += FieldError(
                field = KEY_NZBCAST_HOSTNAMES,
                section = SettingsSection.ACCESS,
                message = "Invalid hostname or IP address: $invalid.",
            )
        }
    }

    private fun validatePlaybackTuning(
        form: Parameters,
        errors: MutableList<FieldError>,
    ) {
        for (setting in TuningSetting.entries) {
            validateIntRange(
                rawValue = form[setting.key],
                field = setting.key,
                section = SettingsSection.PLAYBACK,
                label = setting.label,
                range = setting.range,
                errors = errors,
            )
        }
    }

    private fun validateIntRange(
        rawValue: String?,
        field: String,
        section: SettingsSection,
        label: String,
        range: IntRange,
        errors: MutableList<FieldError>,
        invalidRangeMessage: String = "$label must be a whole number from ${range.first} to ${range.last}.",
    ) {
        if (rawValue.hasLineBreak()) {
            errors += FieldError(
                field = field,
                section = section,
                message = "$label must not contain line breaks.",
            )
            return
        }
        val trimmed = rawValue?.trim().orEmpty()
        if (trimmed.isEmpty()) return
        val parsed = if (trimmed.all { it.isDigit() }) trimmed.toIntOrNull() else null
        if (parsed == null || parsed !in range) {
            errors += FieldError(
                field = field,
                section = section,
                message = invalidRangeMessage,
            )
        }
    }
}

internal fun validateSettingsForm(
    form: Parameters,
    saved: Map<String, String>,
): SettingsValidationResult = SettingsValidator.validate(
    form = form,
    saved = saved,
)
