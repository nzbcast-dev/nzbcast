package nzbcast.server.settings.form

import io.ktor.http.Parameters
import nzbcast.server.blockNumbers
import nzbcast.server.indexerNumbers
import nzbcast.server.parseEnabled
import nzbcast.server.parseTls
import nzbcast.server.settings.BLOCK_PREFIX
import nzbcast.server.settings.CLEAR_PREFIX
import nzbcast.server.settings.DEFAULT_USENET_PORT
import nzbcast.server.settings.INDEXER_PREFIX
import nzbcast.server.settings.PLAIN_NNTP_PORT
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
import nzbcast.server.settings.SUFFIX_SOURCE_SLOT
import nzbcast.server.settings.SUFFIX_TIMEOUT
import nzbcast.server.settings.SUFFIX_TLS
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.SUFFIX_USER
import nzbcast.server.settings.blockPrefix
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.clearKey
import nzbcast.server.settings.indexerKey
import nzbcast.server.settings.indexerPrefix
import nzbcast.server.settings.isChecked

internal fun indexerRowsFromEnvironment(values: Map<String, String>): List<IndexerFormRow> =
    (listOf(1) + indexerNumbers(values)).map { slot ->
        indexerRowFromEnvironment(
            slot = slot,
            values = values,
        )
    }

internal fun blockRowsFromEnvironment(values: Map<String, String>): List<BlockFormRow> =
    blockNumbers(values).map { number ->
        val prefix = blockPrefix(number)
        val port = values["${prefix}${SUFFIX_PORT}"].orEmpty()
        val resolvedPort = port.trim().toIntOrNull() ?: DEFAULT_USENET_PORT
        BlockFormRow(
            slot = number,
            sourceSlot = number,
            host = values["${prefix}${SUFFIX_HOST}"].orEmpty(),
            port = port,
            tls = values["${prefix}${SUFFIX_TLS}"].parseTls(port = resolvedPort),
            username = values["${prefix}${SUFFIX_USER}"].orEmpty(),
            connections = values["${prefix}${SUFFIX_CONNECTIONS}"].orEmpty(),
            quotaGb = values["${prefix}${SUFFIX_QUOTA_GB}"].orEmpty(),
            enabled = values["${prefix}${SUFFIX_ENABLED}"].parseEnabled(),
        )
    }

internal fun parseIndexerRows(form: Parameters): List<IndexerFormRow> {
    val slots = discoverIndexerSlots(form)
    return slots.map { slot ->
        val prefix = indexerPrefix(slot)
        val sourceSlotParameter = "${prefix}${SUFFIX_SOURCE_SLOT}"
        val sourceSlot = if (sourceSlotParameter in form.names()) {
            form[sourceSlotParameter]?.trim()?.toIntOrNull()
        } else {
            slot
        }
        IndexerFormRow(
            slot = slot,
            sourceSlot = sourceSlot,
            name = form["${prefix}${SUFFIX_NAME}"].orEmpty(),
            url = form["${prefix}${SUFFIX_URL}"].orEmpty(),
            apiKey = form["${prefix}${SUFFIX_API_KEY}"].orEmpty(),
            clearApiKey = form.isChecked("${prefix}${SUFFIX_API_KEY}".clearKey()),
            enabled = form.booleanOrNull("${prefix}${SUFFIX_ENABLED}") ?: true,
            timeout = form["${prefix}${SUFFIX_TIMEOUT}"].orEmpty(),
            queryUserAgent = form["${prefix}${SUFFIX_QUERY_USER_AGENT}"].orEmpty(),
            grabUserAgent = form["${prefix}${SUFFIX_GRAB_USER_AGENT}"].orEmpty(),
        )
    }
}

internal fun parseBlockRows(form: Parameters): List<BlockFormRow> {
    val slots = discoverBlockSlots(form)
    return slots.map { slot ->
        val prefix = blockPrefix(slot)
        val sourceSlotParameter = "${prefix}${SUFFIX_SOURCE_SLOT}"
        val sourceSlot = if (sourceSlotParameter in form.names()) {
            form[sourceSlotParameter]?.trim()?.toIntOrNull()
        } else {
            slot
        }
        val port = form["${prefix}${SUFFIX_PORT}"].orEmpty()
        val resolvedPort = port.trim().toIntOrNull() ?: DEFAULT_USENET_PORT
        val tls = form.booleanOrNull("${prefix}${SUFFIX_TLS}") ?: (resolvedPort != PLAIN_NNTP_PORT)
        BlockFormRow(
            slot = slot,
            sourceSlot = sourceSlot,
            host = form["${prefix}${SUFFIX_HOST}"].orEmpty(),
            port = port,
            tls = tls,
            username = form["${prefix}${SUFFIX_USER}"].orEmpty(),
            password = form["${prefix}${SUFFIX_PASS}"].orEmpty(),
            clearPassword = form.isChecked("${prefix}${SUFFIX_PASS}".clearKey()),
            connections = form["${prefix}${SUFFIX_CONNECTIONS}"].orEmpty(),
            quotaGb = form["${prefix}${SUFFIX_QUOTA_GB}"].orEmpty(),
            enabled = form.booleanOrNull("${prefix}${SUFFIX_ENABLED}") ?: true,
        )
    }
}

private fun indexerRowFromEnvironment(
    slot: Int,
    values: Map<String, String>,
): IndexerFormRow {
    val nameKey = indexerKey(
        slot = slot,
        suffix = SUFFIX_NAME,
    )
    val urlKey = indexerKey(
        slot = slot,
        suffix = SUFFIX_URL,
    )
    val enabledKey = indexerKey(
        slot = slot,
        suffix = SUFFIX_ENABLED,
    )
    val timeoutKey = indexerKey(
        slot = slot,
        suffix = SUFFIX_TIMEOUT,
    )
    val queryUserAgentKey = indexerKey(
        slot = slot,
        suffix = SUFFIX_QUERY_USER_AGENT,
    )
    val grabUserAgentKey = indexerKey(
        slot = slot,
        suffix = SUFFIX_GRAB_USER_AGENT,
    )
    return IndexerFormRow(
        slot = slot,
        sourceSlot = slot,
        name = values[nameKey].orEmpty(),
        url = values[urlKey].orEmpty(),
        enabled = values[enabledKey].parseEnabled(),
        timeout = values[timeoutKey].orEmpty(),
        queryUserAgent = values[queryUserAgentKey].orEmpty(),
        grabUserAgent = values[grabUserAgentKey].orEmpty(),
    )
}

private fun discoverIndexerSlots(form: Parameters): List<Int> {
    val slots = sortedSetOf<Int>()
    for (name in form.names()) {
        if (name in PRIMARY_INDEXER_FIELDS) {
            slots += 1
            continue
        }
        val match = EXTRA_INDEXER_FIELD_PATTERN.matchEntire(name)
            ?: CLEAR_EXTRA_INDEXER_PATTERN.matchEntire(name)
            ?: continue
        val slot = match.groupValues[1].toIntOrNull() ?: continue
        if (slot >= 2) slots += slot
    }
    return slots.toList()
}

private fun discoverBlockSlots(form: Parameters): List<Int> {
    val slots = sortedSetOf<Int>()
    for (name in form.names()) {
        val match = BLOCK_FIELD_PATTERN.matchEntire(name)
            ?: CLEAR_BLOCK_PASS_PATTERN.matchEntire(name)
            ?: continue
        val slot = match.groupValues[1].toIntOrNull() ?: continue
        if (slot >= 1) slots += slot
    }
    return slots.toList()
}

private val PRIMARY_INDEXER_FIELDS = setOf(
    indexerKey(
        slot = 1,
        suffix = SUFFIX_URL,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_API_KEY,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_NAME,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_ENABLED,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_TIMEOUT,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_QUERY_USER_AGENT,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_GRAB_USER_AGENT,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_SOURCE_SLOT,
    ),
    indexerKey(
        slot = 1,
        suffix = SUFFIX_API_KEY,
    ).clearKey(),
)

private val INDEXER_FORM_SUFFIXES = listOf(
    SUFFIX_URL,
    SUFFIX_API_KEY,
    SUFFIX_NAME,
    SUFFIX_ENABLED,
    SUFFIX_TIMEOUT,
    SUFFIX_QUERY_USER_AGENT,
    SUFFIX_GRAB_USER_AGENT,
    SUFFIX_SOURCE_SLOT,
).joinToString("|")

private val BLOCK_FORM_SUFFIXES = listOf(
    SUFFIX_HOST,
    SUFFIX_PORT,
    SUFFIX_TLS,
    SUFFIX_USER,
    SUFFIX_PASS,
    SUFFIX_CONNECTIONS,
    SUFFIX_QUOTA_GB,
    SUFFIX_ENABLED,
    SUFFIX_SOURCE_SLOT,
).joinToString("|")

private val EXTRA_INDEXER_FIELD_PATTERN =
    Regex("""${INDEXER_PREFIX}(\d+)_($INDEXER_FORM_SUFFIXES)""")

private val CLEAR_EXTRA_INDEXER_PATTERN =
    Regex("""${CLEAR_PREFIX}${INDEXER_PREFIX}(\d+)_${SUFFIX_API_KEY}""")

private val BLOCK_FIELD_PATTERN =
    Regex("""${BLOCK_PREFIX}(\d+)_($BLOCK_FORM_SUFFIXES)""")

private val CLEAR_BLOCK_PASS_PATTERN =
    Regex("""${CLEAR_PREFIX}${BLOCK_PREFIX}(\d+)_${SUFFIX_PASS}""")
