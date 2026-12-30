package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.TEMPLATE
import kotlinx.html.attributesMapOf
import kotlinx.html.button
import kotlinx.html.checkBoxInput
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.visit
import nzbcast.server.parseTls
import nzbcast.server.playback.BlockUsageSnapshot
import nzbcast.server.playback.formatBlockBytes
import nzbcast.server.settings.form.BlockFormRow
import nzbcast.server.settings.DEFAULT_BLOCK_CONNECTIONS
import nzbcast.server.settings.DEFAULT_USENET_CONNECTIONS
import nzbcast.server.settings.DEFAULT_USENET_PORT
import nzbcast.server.settings.KEY_USENET_CONNECTIONS
import nzbcast.server.settings.KEY_USENET_HOST
import nzbcast.server.settings.KEY_USENET_PASS
import nzbcast.server.settings.KEY_USENET_PORT
import nzbcast.server.settings.KEY_USENET_TLS
import nzbcast.server.settings.KEY_USENET_USER
import nzbcast.server.settings.MAX_CONNECTIONS
import nzbcast.server.settings.MIN_CONNECTIONS
import nzbcast.server.settings.PARAM_SLOT
import nzbcast.server.settings.PLAIN_NNTP_PORT
import nzbcast.server.settings.ROUTE_RESET_BLOCK_USAGE
import nzbcast.server.settings.SUFFIX_CONNECTIONS
import nzbcast.server.settings.SUFFIX_ENABLED
import nzbcast.server.settings.SUFFIX_HOST
import nzbcast.server.settings.SUFFIX_PASS
import nzbcast.server.settings.SUFFIX_PORT
import nzbcast.server.settings.SUFFIX_QUOTA_GB
import nzbcast.server.settings.SUFFIX_SOURCE_SLOT
import nzbcast.server.settings.SUFFIX_TLS
import nzbcast.server.settings.SUFFIX_USER
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.blockKey
import nzbcast.server.settings.blockPrefix
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.clearKey
import nzbcast.server.settings.hasValue

internal fun FlowContent.usenetPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    isChecked: (String) -> Boolean,
    blocks: List<BlockFormRow>,
    blockUsage: Map<Int, BlockUsageSnapshot>,
    validation: SettingsValidationResult?,
) {
    val savedPassword = !savedValues[KEY_USENET_PASS].isNullOrBlank()
    val savedPort = savedValues[KEY_USENET_PORT]?.trim()?.toIntOrNull() ?: DEFAULT_USENET_PORT
    val primaryTls = submittedForm?.booleanOrNull(KEY_USENET_TLS)
        ?: savedValues[KEY_USENET_TLS].parseTls(port = savedPort)
    val clearUsenetPass = KEY_USENET_PASS.clearKey()

    settingsCard(
        section = SettingsSection.USENET,
        title = "Primary Usenet Provider",
        description = "Where releases stream from first.",
    ) {
        div(SettingsHtml.Css.FIELDS) {
            textField(
                name = KEY_USENET_HOST,
                label = "Host",
                value = scalar(KEY_USENET_HOST),
                placeholder = "news.example.com",
                columns = 4,
                required = true,
                errors = validation?.errorsForField(KEY_USENET_HOST).orEmpty(),
            )
            textField(
                name = KEY_USENET_PORT,
                label = "Port",
                value = scalar(KEY_USENET_PORT),
                placeholder = DEFAULT_USENET_PORT.toString(),
                columns = 2,
                numeric = true,
                errors = validation?.errorsForField(KEY_USENET_PORT).orEmpty(),
            )
            textField(
                name = KEY_USENET_USER,
                label = "User",
                value = scalar(KEY_USENET_USER),
                placeholder = "Optional",
                columns = 3,
                errors = validation?.errorsForField(KEY_USENET_USER).orEmpty(),
            )
            secretField(
                name = KEY_USENET_PASS,
                label = "Password",
                hasSaved = savedPassword,
                required = false,
                reenterRequired = submittedForm.hasValue(KEY_USENET_PASS),
                columns = 3,
                errors = validation?.errorsForField(KEY_USENET_PASS).orEmpty(),
                clearName = if (savedPassword) clearUsenetPass else null,
                clearChecked = isChecked(clearUsenetPass),
            )
            textField(
                name = KEY_USENET_CONNECTIONS,
                label = "Connections",
                value = scalar(KEY_USENET_CONNECTIONS),
                placeholder = DEFAULT_USENET_CONNECTIONS.toString(),
                hint = "Your plan's limit at most (${MIN_CONNECTIONS} to ${MAX_CONNECTIONS}).",
                columns = 3,
                numeric = true,
                errors = validation?.errorsForField(KEY_USENET_CONNECTIONS).orEmpty(),
            )
            val tlsClasses =
                "${SettingsHtml.Css.FIELD_GROUP} ${SettingsHtml.Css.span(3)} ${SettingsHtml.Css.CHECKBOX_FIELD}"
            div(tlsClasses) {
                hiddenInput(name = KEY_USENET_TLS) { value = SettingsHtml.Doc.BOOL_FALSE }
                label(SettingsHtml.Css.CHECKBOX_ROW) {
                    htmlFor = KEY_USENET_TLS
                    checkBoxInput(name = KEY_USENET_TLS) {
                        id = KEY_USENET_TLS
                        value = SettingsHtml.Doc.BOOL_TRUE
                        checked = primaryTls
                    }
                    span { +"Use TLS (recommended)" }
                }
                span(SettingsHtml.Css.HINT) {
                    +"Port $DEFAULT_USENET_PORT uses TLS; port $PLAIN_NNTP_PORT uses plain NNTP."
                }
            }
        }
        cardFooter(
            testAttributeName = SettingsHtml.Attr.DATA_TEST_USENET,
            testAttributeValue = SettingsHtml.Doc.TEST_KIND_PRIMARY_USENET,
            buttonId = SettingsHtml.Id.TEST_USENET_PRIMARY,
            resultId = SettingsHtml.Id.TEST_RESULT_USENET_PRIMARY,
        )

        div(SettingsHtml.Css.SUBSECTION) {
            h3 { +"Block Accounts" }
            p(SettingsHtml.Css.MUTED) {
                +"Optional. Asked in order for articles the primary provider has lost. Pick ones on other "
                +"backbones, or one provider's servers in other regions."
            }
            p(SettingsHtml.Css.MUTED) {
                id = SettingsHtml.Id.BLOCKS_EMPTY
                if (blocks.isNotEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
                +"No block accounts configured."
            }
            div(SettingsHtml.Css.CARD_LIST) {
                id = SettingsHtml.Id.BLOCK_LIST
                blocks.forEachIndexed { index, row ->
                    blockCard(
                        displayPosition = index + 1,
                        row = row,
                        savedValues = savedValues,
                        validation = validation,
                        usage = blockUsage[row.slot],
                    )
                }
            }
            TEMPLATE(
                initialAttributes = attributesMapOf(
                    key = SettingsHtml.Attr.ID,
                    value = SettingsHtml.Id.BLOCK_TEMPLATE,
                ),
                consumer = consumer,
            ).visit {
                blockCard(
                    displayPosition = 1,
                    row = BlockFormRow(
                        slot = 0,
                        sourceSlot = null,
                    ),
                    savedValues = emptyMap(),
                    validation = null,
                    isTemplate = true,
                )
            }
            div(SettingsHtml.Css.ADD_ROW) {
                button(
                    classes = SettingsHtml.Css.BUTTON_ACCENT,
                    type = ButtonType.button,
                ) {
                    id = SettingsHtml.Id.ADD_BLOCK
                    +"+ Add Block Server"
                }
            }
        }
    }
}

private fun FlowContent.blockCard(
    displayPosition: Int,
    row: BlockFormRow,
    savedValues: Map<String, String>,
    validation: SettingsValidationResult?,
    usage: BlockUsageSnapshot? = null,
    isTemplate: Boolean = false,
) {
    val slot = if (isTemplate) 0 else row.slot
    val prefix = if (isTemplate) "" else blockPrefix(slot)
    val hasSavedPassword = !isTemplate && row.sourceSlot?.let { source ->
        savedValues[
            blockKey(
                slot = source,
                suffix = SUFFIX_PASS,
            ),
        ]
    }?.isNotBlank() == true
    val cardTitle = row.host.trim().ifEmpty { "Block Server #$displayPosition" }

    div(SettingsHtml.Css.ITEM_CARD) {
        attributes[SettingsHtml.Attr.DATA_BLOCK_CARD] = ""
        attributes[SettingsHtml.Attr.DATA_SAVED_HAS_PASS] = if (hasSavedPassword) FLAG_TRUE else FLAG_FALSE

        hiddenInput {
            attributes[SettingsHtml.Attr.DATA_PART] = SUFFIX_SOURCE_SLOT
            if (!isTemplate) name = "$prefix${SUFFIX_SOURCE_SLOT}"
            value = row.sourceSlot?.toString().orEmpty()
        }

        cardHeader(
            displayPosition = displayPosition,
            cardTitle = cardTitle,
            removeAttribute = SettingsHtml.Attr.DATA_REMOVE_BLOCK,
        )

        div(SettingsHtml.Css.FIELDS) {
            cardTextField(
                prefix = prefix,
                part = SUFFIX_HOST,
                label = "Host",
                value = row.host,
                placeholder = "block.example.com",
                columns = 4,
                required = true,
                isTemplate = isTemplate,
                errors = if (isTemplate) emptyList() else validation?.errorsForField("$prefix${SUFFIX_HOST}").orEmpty(),
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_PORT,
                label = "Port",
                value = row.port,
                placeholder = DEFAULT_USENET_PORT.toString(),
                columns = 2,
                required = false,
                numeric = true,
                isTemplate = isTemplate,
                errors = if (isTemplate) emptyList() else validation?.errorsForField("$prefix${SUFFIX_PORT}").orEmpty(),
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_USER,
                label = "User",
                value = row.username,
                placeholder = "Optional",
                columns = 3,
                required = false,
                isTemplate = isTemplate,
                errors = if (isTemplate) emptyList() else validation?.errorsForField("$prefix${SUFFIX_USER}").orEmpty(),
            )
            cardSecretField(
                prefix = prefix,
                part = SUFFIX_PASS,
                clearPart = PART_CLEAR_PASS,
                clearName = "$prefix${SUFFIX_PASS}".clearKey(),
                label = "Password",
                hasSaved = hasSavedPassword,
                clearChecked = row.clearPassword,
                required = false,
                reenterRequired = !isTemplate && row.password.isNotBlank(),
                columns = 3,
                isTemplate = isTemplate,
                errors = if (isTemplate) emptyList() else validation?.errorsForField("$prefix${SUFFIX_PASS}").orEmpty(),
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_CONNECTIONS,
                label = "Connections",
                value = row.connections,
                placeholder = DEFAULT_BLOCK_CONNECTIONS.toString(),
                columns = 2,
                required = false,
                numeric = true,
                isTemplate = isTemplate,
                errors = if (isTemplate) {
                    emptyList()
                } else {
                    validation?.errorsForField("$prefix${SUFFIX_CONNECTIONS}").orEmpty()
                },
            )
            cardTextField(
                prefix = prefix,
                part = SUFFIX_QUOTA_GB,
                label = "Quota (GB)",
                value = row.quotaGb,
                placeholder = "Unlimited",
                columns = 2,
                required = false,
                numeric = true,
                isTemplate = isTemplate,
                errors = if (isTemplate) {
                    emptyList()
                } else {
                    validation?.errorsForField("$prefix${SUFFIX_QUOTA_GB}").orEmpty()
                },
            )
            cardCheckboxField(
                prefix = prefix,
                part = SUFFIX_TLS,
                label = "Use TLS",
                checked = row.tls,
                columns = 2,
                isTemplate = isTemplate,
            )
            cardCheckboxField(
                prefix = prefix,
                part = SUFFIX_ENABLED,
                label = "Enabled",
                checked = row.enabled,
                columns = 2,
                isTemplate = isTemplate,
            )
        }

        cardFooter(testAttributeName = SettingsHtml.Attr.DATA_TEST_BLOCK)

        usage?.let { snapshot ->
            blockUsageRow(
                usage = snapshot,
                sourceSlot = row.sourceSlot,
            )
        }
    }
}

private fun FlowContent.blockUsageRow(
    usage: BlockUsageSnapshot,
    sourceSlot: Int?,
) {
    div(SettingsHtml.Css.BLOCK_USAGE) {
        attributes[SettingsHtml.Attr.DATA_BLOCK_USAGE] = ""

        div(SettingsHtml.Css.BLOCK_USAGE_META) {
            span {
                attributes[SettingsHtml.Attr.DATA_BLOCK_USAGE_TEXT] = ""
                +formatBlockUsageText(usage)
            }
            if (usage.quotaReached) {
                span(SettingsHtml.Css.STATUS_FAILED) {
                    attributes[SettingsHtml.Attr.DATA_BLOCK_QUOTA_BADGE] = ""
                    +"Quota reached"
                }
            }
            span(SettingsHtml.Css.TEST_RESULT) {
                attributes[SettingsHtml.Attr.DATA_BLOCK_USAGE_STATUS] = ""
                attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.STATUS
                attributes[SettingsHtml.Attr.ARIA_LIVE] = SettingsHtml.Attr.ARIA_LIVE_POLITE
                attributes[SettingsHtml.Attr.HIDDEN] = ""
            }
        }

        sourceSlot?.let { slot ->
            button(
                classes = SettingsHtml.Css.BUTTON_SECONDARY,
                type = ButtonType.button,
            ) {
                attributes[SettingsHtml.Attr.DATA_RESET_BLOCK_USAGE] = "$ROUTE_RESET_BLOCK_USAGE?$PARAM_SLOT=$slot"
                disabled = usage.articles == 0L && usage.bytes == 0L
                +"Reset usage"
            }
        }
    }
}

internal fun formatBlockUsageText(usage: BlockUsageSnapshot): String {
    val bytesText = formatBlockBytes(usage.bytes)
    val articlesText = formatCount(
        count = usage.articles,
        singular = "article",
    )
    val quotaText = usage.quotaGb?.let { " / $it GB" }.orEmpty()

    return "Used: $bytesText$quotaText ($articlesText)"
}
