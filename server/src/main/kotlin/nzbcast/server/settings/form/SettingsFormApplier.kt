package nzbcast.server.settings.form

import io.ktor.http.Parameters
import nzbcast.server.catalog.TrendingSource
import nzbcast.server.settings.BLOCK_PREFIX
import nzbcast.server.settings.INDEXER_PREFIX
import nzbcast.server.settings.KEY_NZBCAST_ANIME_LIBRARY
import nzbcast.server.settings.KEY_NZBCAST_BLOCKED_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_CLAMP_RELEASE_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_CODEC_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_EXTERNAL_SEGMENTS
import nzbcast.server.settings.KEY_NZBCAST_FALLBACK_OUTRO
import nzbcast.server.settings.KEY_NZBCAST_HDR_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_HIDE_PLAYED_IN_LATEST
import nzbcast.server.settings.KEY_NZBCAST_HOSTNAMES
import nzbcast.server.settings.KEY_NZBCAST_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_LOG_REQUESTS
import nzbcast.server.settings.KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_MAX_AGE_DAYS
import nzbcast.server.settings.KEY_NZBCAST_MAX_QUALITY
import nzbcast.server.settings.KEY_NZBCAST_MAX_SIZE_GB
import nzbcast.server.settings.KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD
import nzbcast.server.settings.KEY_NZBCAST_PLAYABILITY_CHECK
import nzbcast.server.settings.KEY_NZBCAST_PREFERRED_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_PREFER_HEARING_IMPAIRED
import nzbcast.server.settings.KEY_NZBCAST_PREWARM_NEXT_EPISODE
import nzbcast.server.settings.KEY_NZBCAST_REGION
import nzbcast.server.settings.KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS
import nzbcast.server.settings.KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS
import nzbcast.server.settings.KEY_NZBCAST_REMUX_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_SEASONAL_ANIME
import nzbcast.server.settings.KEY_NZBCAST_SERVER_NAME
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLES
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLE_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_TRENDING_SOURCES
import nzbcast.server.settings.TuningSetting
import nzbcast.server.settings.UserAgentSetting
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.KEY_USENET_CONNECTIONS
import nzbcast.server.settings.KEY_USENET_HOST
import nzbcast.server.settings.KEY_USENET_PASS
import nzbcast.server.settings.KEY_USENET_PORT
import nzbcast.server.settings.KEY_USENET_TLS
import nzbcast.server.settings.KEY_USENET_USER
import nzbcast.server.settings.SUFFIX_API_KEY
import nzbcast.server.settings.SUFFIX_CONNECTIONS
import nzbcast.server.settings.SUFFIX_ENABLED
import nzbcast.server.settings.SUFFIX_GRAB_USER_AGENT
import nzbcast.server.settings.SUFFIX_HOST
import nzbcast.server.settings.SUFFIX_NAME
import nzbcast.server.settings.SUFFIX_PASS
import nzbcast.server.settings.SUFFIX_PORT
import nzbcast.server.settings.SUFFIX_QUERY_USER_AGENT
import nzbcast.server.settings.SUFFIX_QUOTA_GB
import nzbcast.server.settings.SUFFIX_TIMEOUT
import nzbcast.server.settings.SUFFIX_TLS
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.SUFFIX_USER
import nzbcast.server.settings.blockKey
import nzbcast.server.settings.blockPrefix
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.clean
import nzbcast.server.settings.clearKey
import nzbcast.server.settings.indexerKey
import nzbcast.server.settings.indexerPrefix
import nzbcast.server.settings.isChecked
import nzbcast.server.settings.resolveTargetBoundSecret
import nzbcast.server.settings.trendingSourcesOrNull

/** Applies [form] onto [saved] for server.env persistence, compacting indexer and block server slots. */
internal fun applySettingsFormValues(
    form: Parameters,
    saved: Map<String, String>,
): Map<String, String> {
    val values = saved.toMutableMap()
    applyScalarSettings(
        form = form,
        saved = saved,
        values = values,
    )
    applyIndexers(
        form = form,
        saved = saved,
        values = values,
    )
    applyBlocks(
        form = form,
        saved = saved,
        values = values,
    )
    return values
}

private fun applyScalarSettings(
    form: Parameters,
    saved: Map<String, String>,
    values: MutableMap<String, String>,
) {
    // Secrets without a target address: blank keeps existing, non-blank replaces, CLEAR_ removes.
    form[KEY_TMDB_READ_TOKEN]?.clean()?.takeIf { it.isNotEmpty() }?.let { values[KEY_TMDB_READ_TOKEN] = it }
    if (form.isChecked(KEY_OMDB_API_KEY.clearKey())) {
        values -= KEY_OMDB_API_KEY
    } else {
        form[KEY_OMDB_API_KEY]?.clean()?.takeIf { it.isNotEmpty() }?.let { values[KEY_OMDB_API_KEY] = it }
    }
    form[KEY_NZBCAST_PASSWORD]?.clean()?.takeIf { it.isNotEmpty() }?.let { values[KEY_NZBCAST_PASSWORD] = it }

    // Plain scalar fields: present values overwrite (or remove when cleared to blank for optional keys).
    for (name in PLAIN_SCALAR_KEYS) {
        val rawValue = form[name] ?: continue
        val cleaned = rawValue.clean()
        if (name in OPTIONAL_REMOVABLE_KEYS) {
            values.putOrRemove(
                key = name,
                value = cleaned,
            )
        } else {
            values[name] = cleaned
        }
    }
    for (name in BOOLEAN_SCALAR_KEYS) {
        form.booleanOrNull(name)?.let { values[name] = it.toString() }
    }

    form.trendingSourcesOrNull()?.let { sources ->
        values.putOrRemove(
            key = KEY_NZBCAST_TRENDING_SOURCES,
            value = TrendingSource.toSetting(sources),
        )
    }

    // Primary Usenet password with anti-exfiltration and explicit clear support.
    val submittedHost = form[KEY_USENET_HOST]?.clean() ?: saved[KEY_USENET_HOST]?.trim().orEmpty()
    val resolvedPassword = resolveTargetBoundSecret(
        typed = form[KEY_USENET_PASS],
        cleared = form.isChecked(KEY_USENET_PASS.clearKey()),
        submittedTarget = submittedHost,
        savedTarget = saved[KEY_USENET_HOST],
        savedSecret = saved[KEY_USENET_PASS],
    )
    values.putOrRemove(
        key = KEY_USENET_PASS,
        value = resolvedPassword.orEmpty(),
    )
}

private fun applyIndexers(
    form: Parameters,
    saved: Map<String, String>,
    values: MutableMap<String, String>,
) {
    val rows = parseIndexerRows(form)
    values.keys.removeAll { INDEXER_KEY_PATTERN.matches(it) }
    rows.forEachIndexed { index, row ->
        writeIndexerRow(
            targetSlot = index + 1,
            row = row,
            saved = saved,
            values = values,
        )
    }
}

private fun writeIndexerRow(
    targetSlot: Int,
    row: IndexerFormRow,
    saved: Map<String, String>,
    values: MutableMap<String, String>,
) {
    val prefix = indexerPrefix(targetSlot)
    val url = row.url.clean()
    values["${prefix}${SUFFIX_URL}"] = url

    val name = row.name.clean()
    if (name.isNotEmpty()) values["${prefix}${SUFFIX_NAME}"] = name
    val timeout = row.timeout.clean()
    if (timeout.isNotEmpty()) values["${prefix}${SUFFIX_TIMEOUT}"] = timeout
    val queryUserAgent = row.queryUserAgent.clean()
    if (queryUserAgent.isNotEmpty()) values["${prefix}${SUFFIX_QUERY_USER_AGENT}"] = queryUserAgent
    val grabUserAgent = row.grabUserAgent.clean()
    if (grabUserAgent.isNotEmpty()) values["${prefix}${SUFFIX_GRAB_USER_AGENT}"] = grabUserAgent
    values["${prefix}${SUFFIX_ENABLED}"] = row.enabled.toString()

    val apiKey = resolveTargetBoundSecret(
        typed = row.apiKey,
        cleared = row.clearApiKey,
        submittedTarget = url,
        savedTarget = row.sourceSlot?.let { slot ->
            saved[
                indexerKey(
                    slot = slot,
                    suffix = SUFFIX_URL,
                ),
            ]
        },
        savedSecret = row.sourceSlot?.let { slot ->
            saved[
                indexerKey(
                    slot = slot,
                    suffix = SUFFIX_API_KEY,
                ),
            ]
        },
    )
    if (apiKey != null) values["${prefix}${SUFFIX_API_KEY}"] = apiKey
}

private fun applyBlocks(
    form: Parameters,
    saved: Map<String, String>,
    values: MutableMap<String, String>,
) {
    val rows = parseBlockRows(form)
    values.keys.removeAll { BLOCK_KEY_PATTERN.matches(it) }
    rows.forEachIndexed { index, row ->
        writeBlockRow(
            targetSlot = index + 1,
            row = row,
            saved = saved,
            values = values,
        )
    }
}

private fun writeBlockRow(
    targetSlot: Int,
    row: BlockFormRow,
    saved: Map<String, String>,
    values: MutableMap<String, String>,
) {
    val prefix = blockPrefix(targetSlot)
    val host = row.host.clean()
    values["${prefix}${SUFFIX_HOST}"] = host
    row.port.clean().takeIf { it.isNotEmpty() }?.let { values["${prefix}${SUFFIX_PORT}"] = it }
    values["${prefix}${SUFFIX_TLS}"] = row.tls.toString()
    row.username.clean().takeIf { it.isNotEmpty() }?.let { values["${prefix}${SUFFIX_USER}"] = it }
    row.connections.clean().takeIf { it.isNotEmpty() }?.let { values["${prefix}${SUFFIX_CONNECTIONS}"] = it }
    row.quotaGb.clean().takeIf { it.isNotEmpty() }?.let { values["${prefix}${SUFFIX_QUOTA_GB}"] = it }
    values["${prefix}${SUFFIX_ENABLED}"] = row.enabled.toString()

    val password = resolveTargetBoundSecret(
        typed = row.password,
        cleared = row.clearPassword,
        submittedTarget = host,
        savedTarget = row.sourceSlot?.let { slot ->
            saved[
                blockKey(
                    slot = slot,
                    suffix = SUFFIX_HOST,
                ),
            ]
        },
        savedSecret = row.sourceSlot?.let { slot ->
            saved[
                blockKey(
                    slot = slot,
                    suffix = SUFFIX_PASS,
                ),
            ]
        },
    )
    if (password != null) values["${prefix}${SUFFIX_PASS}"] = password
}

private fun MutableMap<String, String>.putOrRemove(
    key: String,
    value: String,
) {
    if (value.isEmpty()) {
        this -= key
    } else {
        this[key] = value
    }
}

private val OPTIONAL_REMOVABLE_KEYS = buildSet {
    add(KEY_NZBCAST_MAX_QUALITY)
    add(KEY_NZBCAST_HDR_PREFERENCE)
    add(KEY_NZBCAST_REMUX_PREFERENCE)
    add(KEY_NZBCAST_CODEC_PREFERENCE)
    add(KEY_NZBCAST_MAX_SIZE_GB)
    add(KEY_NZBCAST_MAX_AGE_DAYS)
    add(KEY_NZBCAST_PREFERRED_GROUPS)
    add(KEY_NZBCAST_BLOCKED_GROUPS)
    add(KEY_NZBCAST_REGION)
    add(KEY_NZBCAST_SERVER_NAME)
    add(KEY_USENET_PORT)
    add(KEY_USENET_USER)
    add(KEY_USENET_CONNECTIONS)
    add(KEY_NZBCAST_HOSTNAMES)
    TuningSetting.entries.mapTo(this) { it.key }
    UserAgentSetting.entries.mapTo(this) { it.key }
}

private val PLAIN_SCALAR_KEYS = buildList {
    add(KEY_NZBCAST_LANGUAGE)
    add(KEY_NZBCAST_SUBTITLE_LANGUAGE)
    add(KEY_NZBCAST_SUBTITLES)
    add(KEY_USENET_HOST)
    addAll(OPTIONAL_REMOVABLE_KEYS)
}

private val BOOLEAN_SCALAR_KEYS = listOf(
    KEY_USENET_TLS,
    KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY,
    KEY_NZBCAST_HIDE_PLAYED_IN_LATEST,
    KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS,
    KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS,
    KEY_NZBCAST_PREWARM_NEXT_EPISODE,
    KEY_NZBCAST_PREFER_HEARING_IMPAIRED,
    KEY_NZBCAST_CLAMP_RELEASE_GROUPS,
    KEY_NZBCAST_PLAYABILITY_CHECK,
    KEY_NZBCAST_EXTERNAL_SEGMENTS,
    KEY_NZBCAST_FALLBACK_OUTRO,
    KEY_NZBCAST_ANIME_LIBRARY,
    KEY_NZBCAST_SEASONAL_ANIME,
    KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE,
    KEY_NZBCAST_LOG_REQUESTS,
)

private val INDEXER_PERSISTED_SUFFIXES = listOf(
    SUFFIX_URL,
    SUFFIX_API_KEY,
    SUFFIX_NAME,
    SUFFIX_ENABLED,
    SUFFIX_TIMEOUT,
    SUFFIX_QUERY_USER_AGENT,
    SUFFIX_GRAB_USER_AGENT,
).joinToString("|")

private val BLOCK_PERSISTED_SUFFIXES = listOf(
    SUFFIX_HOST,
    SUFFIX_PORT,
    SUFFIX_TLS,
    SUFFIX_USER,
    SUFFIX_PASS,
    SUFFIX_CONNECTIONS,
    SUFFIX_QUOTA_GB,
    SUFFIX_ENABLED,
).joinToString("|")

private val INDEXER_KEY_PATTERN =
    Regex("""${INDEXER_PREFIX}(?:\d+_)?($INDEXER_PERSISTED_SUFFIXES)""")

private val BLOCK_KEY_PATTERN =
    Regex("""${BLOCK_PREFIX}\d+_($BLOCK_PERSISTED_SUFFIXES)""")
