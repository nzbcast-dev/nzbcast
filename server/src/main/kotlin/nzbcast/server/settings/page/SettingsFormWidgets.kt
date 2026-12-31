package nzbcast.server.settings.page

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.INPUT
import kotlinx.html.button
import kotlinx.html.checkBoxInput
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.fieldSet
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.textInput
import kotlinx.html.unsafe
import nzbcast.server.settings.CLEAR_PREFIX
import nzbcast.server.settings.ROUTE_HEALTH
import nzbcast.server.settings.SUFFIX_PASS

internal const val FLAG_TRUE = "1"
internal const val FLAG_FALSE = "0"
internal const val PART_CLEAR_PASS = "${CLEAR_PREFIX}${SUFFIX_PASS}"
internal const val SECRET_SET_PLACEHOLDER = "\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022"
internal const val SECRET_UNSET_PLACEHOLDER = "Not set"
internal const val SECRET_REENTER_PLACEHOLDER = "Enter the new value again"
private const val SECRET_SAVED_TITLE = "Saved value is set. Leave blank to keep it."
private const val CLEAR_SAVED_VALUE_LABEL = "Clear saved value"
private const val CLEAR_ICON_SVG =
    "<svg viewBox=\"0 0 12 12\" width=\"10\" height=\"10\" fill=\"none\" stroke=\"currentColor\" " +
        "stroke-width=\"2\" stroke-linecap=\"round\" aria-hidden=\"true\">" +
        "<path d=\"M3 3L9 9M9 3L3 9\"/></svg>"

internal fun FlowContent.settingsCard(
    section: SettingsSection,
    title: String,
    description: String,
    badge: String? = null,
    content: FlowContent.() -> Unit,
) {
    section(SettingsHtml.Css.SETTINGS_CARD) {
        id = section.id
        div(SettingsHtml.Css.SECTION_HEAD) {
            div {
                h2 { +title }
                p(SettingsHtml.Css.MUTED) { +description }
            }
            badge?.let { span(SettingsHtml.Css.RAIL_BADGE) { +it } }
        }
        content()
    }
}

internal fun FlowContent.subGroup(
    title: String,
    description: String,
    open: Boolean = false,
    content: FlowContent.() -> Unit,
) {
    details(SettingsHtml.Css.SUB_GROUP) {
        if (open) this.open = true
        summary { h3 { +title } }
        p(SettingsHtml.Css.MUTED) { +description }
        content()
    }
}

internal fun FlowContent.cardHeader(
    displayPosition: Int,
    cardTitle: String,
    removeAttribute: String,
) {
    div(SettingsHtml.Css.CARD_HEADER) {
        div(SettingsHtml.Css.CARD_TITLE_WRAP) {
            span(SettingsHtml.Css.PRIORITY_BADGE) {
                attributes[SettingsHtml.Attr.DATA_PRIORITY] = ""
                +"#$displayPosition"
            }
            span(SettingsHtml.Css.CARD_TITLE) {
                attributes[SettingsHtml.Attr.DATA_CARD_TITLE] = ""
                +cardTitle
            }
        }
        div(SettingsHtml.Css.CARD_ACTIONS) {
            button(
                classes = SettingsHtml.Css.BUTTON_SECONDARY,
                type = ButtonType.button,
            ) {
                attributes[SettingsHtml.Attr.DATA_MOVE_UP] = ""
                +"Move Up"
            }
            button(
                classes = SettingsHtml.Css.BUTTON_SECONDARY,
                type = ButtonType.button,
            ) {
                attributes[SettingsHtml.Attr.DATA_MOVE_DOWN] = ""
                +"Move Down"
            }
            button(
                classes = SettingsHtml.Css.BUTTON_DANGER,
                type = ButtonType.button,
            ) {
                attributes[removeAttribute] = ""
                +"Remove"
            }
        }
    }
}

internal fun FlowContent.cardFooter(
    testAttributeName: String,
    testAttributeValue: String = "",
    buttonId: String? = null,
    resultId: String? = null,
) {
    div(SettingsHtml.Css.CARD_FOOTER) {
        div(SettingsHtml.Css.TEST_ROW) {
            button(
                classes = SettingsHtml.Css.BUTTON_SECONDARY,
                type = ButtonType.button,
            ) {
                buttonId?.let { id = it }
                attributes[testAttributeName] = testAttributeValue
                +"Test Connection"
            }
            span(SettingsHtml.Css.TEST_RESULT) {
                resultId?.let { id = it }
                attributes[SettingsHtml.Attr.DATA_TEST_RESULT] = ""
                attributes[SettingsHtml.Attr.HIDDEN] = ""
            }
        }
    }
}

internal fun FlowContent.inlineTestAction(
    buttonId: String,
    testKind: String,
    resultId: String,
) {
    button(
        classes = SettingsHtml.Css.BUTTON_SECONDARY,
        type = ButtonType.button,
    ) {
        id = buttonId
        attributes[SettingsHtml.Attr.DATA_TEST] = testKind
        +"Test"
    }
    span(SettingsHtml.Css.TEST_RESULT) {
        id = resultId
        attributes[SettingsHtml.Attr.HIDDEN] = ""
    }
}

internal fun FlowContent.textField(
    name: String,
    label: String,
    value: String,
    placeholder: String? = null,
    hint: String? = null,
    columns: Int = 6,
    required: Boolean = false,
    numeric: Boolean = false,
    errors: List<String> = emptyList(),
) {
    val classes = fieldGroupClasses(
        columns = columns,
        errors = errors,
    )
    div(classes) {
        label {
            htmlFor = name
            span(SettingsHtml.Css.LABEL) {
                +label
                if (required) span(SettingsHtml.Css.REQUIRED) { +"*" }
            }
        }
        textInput(name = name) {
            id = name
            this.value = value
            placeholder?.let { this.placeholder = it }
            if (numeric) attributes[SettingsHtml.Attr.INPUTMODE] = SettingsHtml.Attr.INPUTMODE_NUMERIC
            if (errors.isNotEmpty()) {
                attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(name)
            }
        }
        hint?.let { span(SettingsHtml.Css.HINT) { +it } }
        fieldErrorSpan(
            fieldName = name,
            errors = errors,
        )
    }
}

internal fun FlowContent.selectField(
    name: String,
    label: String,
    selectedValue: String,
    choices: List<Pair<String, String>>,
    columns: Int = 6,
    errors: List<String> = emptyList(),
) {
    val classes = fieldGroupClasses(
        columns = columns,
        errors = errors,
    )
    div(classes) {
        label {
            htmlFor = name
            span(SettingsHtml.Css.LABEL) { +label }
        }
        select {
            id = name
            this.name = name
            if (errors.isNotEmpty()) {
                attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(name)
            }
            for ([choice, choiceLabel] in choices) {
                option {
                    value = choice
                    selected = choice == selectedValue
                    +choiceLabel
                }
            }
        }
        fieldErrorSpan(
            fieldName = name,
            errors = errors,
        )
    }
}

/**
 * Checkboxes that share [name], sent once for each ticked one. A blank is always sent too, so a form with none ticked
 * differs from one without the field.
 */
internal fun FlowContent.checkboxGroupField(
    name: String,
    label: String,
    selectedValues: Set<String>,
    choices: List<Pair<String, String>>,
    errors: List<String> = emptyList(),
) {
    val classes = fieldGroupClasses(
        columns = 6,
        errors = errors,
    )
    fieldSet("$classes ${SettingsHtml.Css.CHECKBOX_GROUP}") {
        id = name
        if (errors.isNotEmpty()) {
            attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
            attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(name)
        }
        legend(SettingsHtml.Css.LABEL) { +label }
        hiddenInput(name = name) { value = "" }
        div(SettingsHtml.Css.CHECKBOX_CHOICES) {
            for ([choice, choiceLabel] in choices) {
                label(SettingsHtml.Css.CHECKBOX_ROW) {
                    checkBoxInput(name = name) {
                        value = choice
                        checked = choice in selectedValues
                    }
                    span { +choiceLabel }
                }
            }
        }
        fieldErrorSpan(
            fieldName = name,
            errors = errors,
        )
    }
}

internal fun FlowContent.checkboxField(
    name: String,
    label: String,
    checked: Boolean,
    hint: String? = null,
    columns: Int = 6,
) {
    val classes =
        "${SettingsHtml.Css.FIELD_GROUP} ${SettingsHtml.Css.span(columns)} ${SettingsHtml.Css.CHECKBOX_FIELD}"
    div(classes) {
        hiddenInput(name = name) { value = SettingsHtml.Doc.BOOL_FALSE }
        label(SettingsHtml.Css.CHECKBOX_ROW) {
            htmlFor = name
            checkBoxInput(name = name) {
                id = name
                value = SettingsHtml.Doc.BOOL_TRUE
                this.checked = checked
            }
            span { +label }
        }
        hint?.let { span(SettingsHtml.Css.HINT) { +it } }
    }
}

internal fun FlowContent.checkboxCardField(
    name: String,
    label: String,
    checked: Boolean,
    hint: String? = null,
) {
    label(SettingsHtml.Css.CHECKBOX_CARD) {
        htmlFor = name
        hiddenInput(name = name) { value = SettingsHtml.Doc.BOOL_FALSE }
        checkBoxInput(name = name) {
            id = name
            value = SettingsHtml.Doc.BOOL_TRUE
            this.checked = checked
        }
        span(SettingsHtml.Css.CHECKBOX_CARD_BODY) {
            span { +label }
            hint?.let { span(SettingsHtml.Css.HINT) { +it } }
        }
    }
}

internal fun FlowContent.secretField(
    name: String,
    label: String,
    hasSaved: Boolean,
    required: Boolean,
    reenterRequired: Boolean = false,
    hint: String? = null,
    columns: Int = 6,
    autocomplete: String = SettingsHtml.Attr.AUTOCOMPLETE_OFF,
    errors: List<String> = emptyList(),
    clearName: String? = null,
    clearChecked: Boolean = false,
    testAction: (FlowContent.() -> Unit)? = null,
) {
    val classes = fieldGroupClasses(
        columns = columns,
        errors = errors,
    )
    val showClearButton = clearName != null && !clearChecked
    val wrapClasses = secretInputWrapClasses(showClearButton = showClearButton)
    div(classes) {
        label {
            htmlFor = name
            span(SettingsHtml.Css.LABEL) {
                +label
                if (required) span(SettingsHtml.Css.REQUIRED) { +"*" }
            }
        }
        div(wrapClasses) {
            passwordInput(name = name) {
                id = name
                attributes[SettingsHtml.Attr.AUTOCOMPLETE] = autocomplete
                attributes[SettingsHtml.Attr.DATA_HAS_SAVED] = if (hasSaved) FLAG_TRUE else FLAG_FALSE
                applySecretHint(
                    hasSaved = hasSaved,
                    clearChecked = clearChecked,
                    reenterRequired = reenterRequired,
                )
                if (errors.isNotEmpty()) {
                    attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                    attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(name)
                }
            }
            if (clearName != null) {
                secretClearControls(
                    clearName = clearName,
                    clearPart = null,
                    targetFieldName = name,
                    clearChecked = clearChecked,
                )
            }
        }
        if (testAction != null) {
            div(SettingsHtml.Css.INLINE_ACTIONS) {
                testAction.invoke(this)
            }
        }
        hint?.let { span(SettingsHtml.Css.HINT) { +it } }
        fieldErrorSpan(
            fieldName = name,
            errors = errors,
        )
    }
}

internal fun FlowContent.cardTextField(
    prefix: String,
    part: String,
    label: String,
    value: String,
    placeholder: String? = null,
    hint: String? = null,
    columns: Int = 6,
    required: Boolean = false,
    numeric: Boolean = false,
    isTemplate: Boolean = false,
    errors: List<String> = emptyList(),
) {
    val fieldName = "$prefix$part"
    val classes = fieldGroupClasses(
        columns = columns,
        errors = errors,
    )
    div(classes) {
        label {
            attributes[SettingsHtml.Attr.DATA_FOR_PART] = part
            if (!isTemplate) htmlFor = fieldName
            span(SettingsHtml.Css.LABEL) {
                +label
                if (required) span(SettingsHtml.Css.REQUIRED) { +"*" }
            }
        }
        textInput {
            attributes[SettingsHtml.Attr.DATA_PART] = part
            if (!isTemplate) {
                name = fieldName
                id = fieldName
                if (errors.isNotEmpty()) {
                    attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                    attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(fieldName)
                }
            }
            this.value = value
            placeholder?.let { this.placeholder = it }
            if (numeric) attributes[SettingsHtml.Attr.INPUTMODE] = SettingsHtml.Attr.INPUTMODE_NUMERIC
        }
        hint?.let { span(SettingsHtml.Css.HINT) { +it } }
        fieldErrorSpan(
            fieldName = if (isTemplate) null else fieldName,
            part = part,
            errors = errors,
        )
    }
}

internal fun FlowContent.cardSecretField(
    prefix: String,
    part: String,
    label: String,
    hasSaved: Boolean,
    required: Boolean,
    reenterRequired: Boolean = false,
    clearPart: String? = null,
    clearName: String? = null,
    clearChecked: Boolean = false,
    hint: String? = null,
    columns: Int = 6,
    isTemplate: Boolean = false,
    errors: List<String> = emptyList(),
) {
    val fieldName = "$prefix$part"
    val classes = fieldGroupClasses(
        columns = columns,
        errors = errors,
    )
    val canClear = hasSaved && !isTemplate && clearName != null && clearPart != null
    val showClearButton = canClear && !clearChecked
    val wrapClasses = secretInputWrapClasses(showClearButton = showClearButton)
    div(classes) {
        label {
            attributes[SettingsHtml.Attr.DATA_FOR_PART] = part
            if (!isTemplate) htmlFor = fieldName
            span(SettingsHtml.Css.LABEL) {
                +label
                if (required) span(SettingsHtml.Css.REQUIRED) { +"*" }
            }
        }
        div(wrapClasses) {
            passwordInput {
                attributes[SettingsHtml.Attr.DATA_PART] = part
                attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_OFF
                if (!isTemplate) {
                    name = fieldName
                    id = fieldName
                    if (errors.isNotEmpty()) {
                        attributes[SettingsHtml.Attr.ARIA_INVALID] = SettingsHtml.Doc.BOOL_TRUE
                        attributes[SettingsHtml.Attr.ARIA_DESCRIBEDBY] = SettingsHtml.Id.errorFor(fieldName)
                    }
                }
                applySecretHint(
                    hasSaved = hasSaved,
                    clearChecked = clearChecked,
                    reenterRequired = reenterRequired,
                )
            }
            if (canClear) {
                secretClearControls(
                    clearName = clearName,
                    clearPart = clearPart,
                    targetFieldName = fieldName,
                    clearChecked = clearChecked,
                )
            }
        }
        hint?.let { span(SettingsHtml.Css.HINT) { +it } }
        fieldErrorSpan(
            fieldName = if (isTemplate) null else fieldName,
            part = part,
            errors = errors,
        )
    }
}

private fun INPUT.applySecretHint(
    hasSaved: Boolean,
    clearChecked: Boolean,
    reenterRequired: Boolean,
) {
    placeholder = when {
        reenterRequired -> SECRET_REENTER_PLACEHOLDER
        hasSaved && !clearChecked -> SECRET_SET_PLACEHOLDER
        else -> SECRET_UNSET_PLACEHOLDER
    }
    if (hasSaved && !clearChecked && !reenterRequired) {
        attributes[SettingsHtml.Attr.TITLE] = SECRET_SAVED_TITLE
    }
}

private fun secretInputWrapClasses(showClearButton: Boolean): String = buildString {
    append(SettingsHtml.Css.SECRET_INPUT_WRAP)
    if (showClearButton) append(" ${SettingsHtml.Css.SECRET_HAS_CLEAR}")
}

private fun FlowContent.secretClearControls(
    clearName: String,
    clearPart: String?,
    targetFieldName: String,
    clearChecked: Boolean,
) {
    hiddenInput(name = clearName) {
        id = clearName
        value = if (clearChecked) SettingsHtml.Doc.BOOL_TRUE else SettingsHtml.Doc.BOOL_FALSE
        attributes[SettingsHtml.Attr.DATA_CLEAR_INPUT] = SettingsHtml.Doc.BOOL_TRUE
        clearPart?.let { attributes[SettingsHtml.Attr.DATA_PART] = it }
    }
    button(
        classes = SettingsHtml.Css.SECRET_CLEAR_BUTTON,
        type = ButtonType.button,
    ) {
        attributes[SettingsHtml.Attr.DATA_CLEAR_SECRET] = targetFieldName
        attributes[SettingsHtml.Attr.ARIA_LABEL] = CLEAR_SAVED_VALUE_LABEL
        attributes[SettingsHtml.Attr.TITLE] = CLEAR_SAVED_VALUE_LABEL
        if (clearChecked) attributes[SettingsHtml.Attr.HIDDEN] = ""
        unsafe { raw(CLEAR_ICON_SVG) }
    }
}

internal fun FlowContent.cardCheckboxField(
    prefix: String,
    part: String,
    label: String,
    checked: Boolean,
    columns: Int = 2,
    isTemplate: Boolean = false,
) {
    val fieldName = "$prefix$part"
    val classes =
        "${SettingsHtml.Css.FIELD_GROUP} ${SettingsHtml.Css.span(columns)} ${SettingsHtml.Css.CHECKBOX_FIELD}"
    div(classes) {
        hiddenInput {
            attributes[SettingsHtml.Attr.DATA_PART] = "$part${SettingsHtml.Doc.HIDDEN_PART_SUFFIX}"
            if (!isTemplate) name = fieldName
            value = SettingsHtml.Doc.BOOL_FALSE
        }
        label(SettingsHtml.Css.CHECKBOX_ROW) {
            attributes[SettingsHtml.Attr.DATA_FOR_PART] = part
            if (!isTemplate) htmlFor = fieldName
            checkBoxInput {
                attributes[SettingsHtml.Attr.DATA_PART] = part
                if (!isTemplate) {
                    name = fieldName
                    id = fieldName
                }
                value = SettingsHtml.Doc.BOOL_TRUE
                this.checked = checked
            }
            span { +label }
        }
    }
}

internal fun FlowContent.fieldErrorSpan(
    fieldName: String?,
    errors: List<String>,
    part: String? = null,
    elementId: String? = null,
) {
    span(SettingsHtml.Css.FIELD_ERROR) {
        val resolvedId = elementId ?: fieldName?.let(SettingsHtml.Id::errorFor)
        resolvedId?.let { id = it }
        part?.let { attributes[SettingsHtml.Attr.DATA_ERROR_PART] = it }
        fieldName?.let { attributes[SettingsHtml.Attr.DATA_ERROR_FOR] = it }
        if (errors.isEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
        +errors.joinToString(" ")
    }
}

internal fun FlowContent.healthCheckButton(label: String) {
    button(
        classes = SettingsHtml.Css.HEALTH_CHECK,
        type = ButtonType.button,
    ) {
        attributes[SettingsHtml.Attr.DATA_HEALTH_CHECK] = ROUTE_HEALTH
        attributes[SettingsHtml.Attr.ARIA_LIVE] = SettingsHtml.Attr.ARIA_LIVE_POLITE
        span(SettingsHtml.Css.HEALTH_LABEL) { +label }
        span(SettingsHtml.Css.HEALTH_ICON) {
            attributes[SettingsHtml.Attr.DATA_HEALTH_ICON] = ""
            attributes[SettingsHtml.Attr.ARIA_HIDDEN] = SettingsHtml.Doc.BOOL_TRUE
        }
    }
}

internal fun fieldGroupClasses(
    columns: Int,
    errors: List<String>,
): String = buildString {
    append("${SettingsHtml.Css.FIELD_GROUP} ${SettingsHtml.Css.span(columns)}")
    if (errors.isNotEmpty()) append(" ${SettingsHtml.Css.FIELD_INVALID}")
}

internal fun formatCount(
    count: Long,
    singular: String,
    plural: String = "${singular}s",
): String = if (count == 1L) "1 $singular" else "$count $plural"
