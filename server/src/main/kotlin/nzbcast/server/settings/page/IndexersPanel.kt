package nzbcast.server.settings.page

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.TEMPLATE
import kotlinx.html.attributesMapOf
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.visit
import nzbcast.server.settings.DEFAULT_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.INDEXERS_ERROR_FIELD
import nzbcast.server.settings.LABEL_INDEXER_GRAB_USER_AGENT
import nzbcast.server.settings.LABEL_INDEXER_QUERY_USER_AGENT
import nzbcast.server.settings.form.IndexerFormRow
import nzbcast.server.settings.MAX_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MIN_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.SUFFIX_API_KEY
import nzbcast.server.settings.SUFFIX_ENABLED
import nzbcast.server.settings.SUFFIX_GRAB_USER_AGENT
import nzbcast.server.settings.SUFFIX_NAME
import nzbcast.server.settings.SUFFIX_QUERY_USER_AGENT
import nzbcast.server.settings.SUFFIX_SOURCE_SLOT
import nzbcast.server.settings.SUFFIX_TIMEOUT
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.indexerKey
import nzbcast.server.settings.indexerPrefix
import nzbcast.server.sources.IndexerStatus

internal fun FlowContent.indexersPanel(
    savedValues: Map<String, String>,
    indexers: List<IndexerFormRow>,
    validation: SettingsValidationResult?,
    indexerStatuses: Map<Int, IndexerStatus>,
) {
    settingsCard(
        section = SettingsSection.INDEXERS,
        title = "Newznab Indexers",
        description = "Searched in priority order. Any standard Newznab indexer API works.",
    ) {
        fieldErrorSpan(
            fieldName = INDEXERS_ERROR_FIELD,
            errors = validation?.errorsForField(INDEXERS_ERROR_FIELD).orEmpty(),
            elementId = SettingsHtml.Id.INDEXERS_LIST_ERROR,
        )
        div(SettingsHtml.Css.CARD_LIST) {
            id = SettingsHtml.Id.INDEXER_LIST
            indexers.forEachIndexed { index, row ->
                indexerCard(
                    displayPosition = index + 1,
                    row = row,
                    savedValues = savedValues,
                    validation = validation,
                    initialStatus = indexerStatuses[row.slot],
                )
            }
        }
        TEMPLATE(
            initialAttributes = attributesMapOf(
                key = SettingsHtml.Attr.ID,
                value = SettingsHtml.Id.INDEXER_TEMPLATE,
            ),
            consumer = consumer,
        ).visit {
            indexerCard(
                displayPosition = 1,
                row = IndexerFormRow(
                    slot = 0,
                    sourceSlot = null,
                ),
                savedValues = emptyMap(),
                validation = null,
                initialStatus = null,
                isTemplate = true,
            )
        }
        div(SettingsHtml.Css.ADD_ROW) {
            button(
                classes = SettingsHtml.Css.BUTTON_ACCENT,
                type = ButtonType.button,
            ) {
                id = SettingsHtml.Id.ADD_INDEXER
                +"+ Add Indexer"
            }
        }
    }
}

private fun FlowContent.indexerCard(
    displayPosition: Int,
    row: IndexerFormRow,
    savedValues: Map<String, String>,
    validation: SettingsValidationResult?,
    initialStatus: IndexerStatus?,
    isTemplate: Boolean = false,
) {
    val slot = if (isTemplate) 0 else row.slot
    val prefix = if (isTemplate) "" else indexerPrefix(slot)
    val hasSavedKey = !isTemplate && row.sourceSlot?.let { source ->
        savedValues[
            indexerKey(
                slot = source,
                suffix = SUFFIX_API_KEY,
            ),
        ]
    }?.isNotBlank() == true
    val cardTitle = row.name.trim().ifEmpty { row.url.trim().ifEmpty { "Indexer #$displayPosition" } }

    div(SettingsHtml.Css.ITEM_CARD) {
        attributes[SettingsHtml.Attr.DATA_INDEXER_CARD] = ""
        attributes[SettingsHtml.Attr.DATA_SAVED_HAS_KEY] = if (hasSavedKey) FLAG_TRUE else FLAG_FALSE

        hiddenInput {
            attributes[SettingsHtml.Attr.DATA_PART] = SUFFIX_SOURCE_SLOT
            if (!isTemplate) name = "$prefix${SUFFIX_SOURCE_SLOT}"
            value = row.sourceSlot?.toString().orEmpty()
        }

        cardHeader(
            displayPosition = displayPosition,
            cardTitle = cardTitle,
            removeAttribute = SettingsHtml.Attr.DATA_REMOVE_INDEXER,
        )

        div(SettingsHtml.Css.FIELDS) {
            cardTextField(
                prefix = prefix,
                part = SUFFIX_NAME,
                label = "Name",
                value = row.name,
                placeholder = "Optional display name (e.g. Main)",
                columns = 3,
                required = false,
                isTemplate = isTemplate,
                errors = if (isTemplate) emptyList() else validation?.errorsForField("$prefix${SUFFIX_NAME}").orEmpty(),
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_TIMEOUT,
                label = "Timeout (seconds)",
                value = row.timeout,
                placeholder = DEFAULT_INDEXER_TIMEOUT_SECONDS.toString(),
                hint = "${MIN_INDEXER_TIMEOUT_SECONDS} to ${MAX_INDEXER_TIMEOUT_SECONDS} seconds.",
                columns = 3,
                required = false,
                numeric = true,
                isTemplate = isTemplate,
                errors = if (isTemplate) {
                    emptyList()
                } else {
                    validation?.errorsForField("$prefix${SUFFIX_TIMEOUT}").orEmpty()
                },
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_URL,
                label = "API address",
                value = row.url,
                placeholder = "https://indexer.example/api",
                hint = "Usually ends in /api.",
                columns = 6,
                required = true,
                isTemplate = isTemplate,
                errors = if (isTemplate) emptyList() else validation?.errorsForField("$prefix${SUFFIX_URL}").orEmpty(),
            )
            cardSecretField(
                prefix = prefix,
                part = SUFFIX_API_KEY,
                label = "API key",
                hasSaved = hasSavedKey,
                required = true,
                reenterRequired = !isTemplate && row.apiKey.isNotBlank(),
                hint = "On the indexer's site, in your profile or account page.",
                columns = 4,
                isTemplate = isTemplate,
                errors = if (isTemplate) {
                    emptyList()
                } else {
                    validation?.errorsForField("$prefix${SUFFIX_API_KEY}").orEmpty()
                },
            )
            cardCheckboxField(
                prefix = prefix,
                part = SUFFIX_ENABLED,
                label = "Enabled",
                checked = row.enabled,
                columns = 2,
                isTemplate = isTemplate,
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_QUERY_USER_AGENT,
                label = LABEL_INDEXER_QUERY_USER_AGENT,
                value = row.queryUserAgent,
                placeholder = USER_AGENT_INHERIT_PLACEHOLDER,
                hint = "Optional override for searches and capability checks on this indexer.",
                columns = 3,
                required = false,
                isTemplate = isTemplate,
                errors = if (isTemplate) {
                    emptyList()
                } else {
                    validation?.errorsForField("$prefix${SUFFIX_QUERY_USER_AGENT}").orEmpty()
                },
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_GRAB_USER_AGENT,
                label = LABEL_INDEXER_GRAB_USER_AGENT,
                value = row.grabUserAgent,
                placeholder = USER_AGENT_INHERIT_PLACEHOLDER,
                hint = "Optional override for downloading NZB files from this indexer.",
                columns = 3,
                required = false,
                isTemplate = isTemplate,
                errors = if (isTemplate) {
                    emptyList()
                } else {
                    validation?.errorsForField("$prefix${SUFFIX_GRAB_USER_AGENT}").orEmpty()
                },
            )
        }

        cardFooter(testAttributeName = SettingsHtml.Attr.DATA_TEST_INDEXER)
        initialStatus?.let { indexerStatus(it) }
    }
}

private fun FlowContent.indexerStatus(status: IndexerStatus) {
    when (status) {
        is IndexerStatus.Working -> p(SettingsHtml.Css.STATUS_WORKING) {
            +"Connected to ${status.name}. The key works."
        }
        is IndexerStatus.Failed -> p(SettingsHtml.Css.STATUS_FAILED) {
            +"Indexer check failed: ${status.reason}"
        }
    }
}

private const val USER_AGENT_INHERIT_PLACEHOLDER = "Inherits Access & Network default"
