package nzbcast.server.settings

import io.ktor.http.Parameters
import nzbcast.server.catalog.TrendingSource

private val TRUE_BOOLEAN_VALUES = setOf(
    "true",
    "on",
    "1",
    "yes",
)

private val FALSE_BOOLEAN_VALUES = setOf(
    "false",
    "off",
    "0",
    "no",
)

internal fun String?.hasLineBreak(): Boolean =
    this != null && ('\r' in this || '\n' in this)

internal fun String?.hasControlCharacters(): Boolean =
    this != null && any { it.code < 0x20 || it.code == 0x7f }

internal fun String.parseBooleanFlag(): Boolean? = when (trim().lowercase()) {
    in TRUE_BOOLEAN_VALUES -> true
    in FALSE_BOOLEAN_VALUES -> false
    else -> null
}

/** The trending checkboxes that are ticked; null when the form does not have them. */
internal fun Parameters.trendingSourcesOrNull(): Set<TrendingSource>? =
    getAll(KEY_NZBCAST_TRENDING_SOURCES)?.mapNotNull(TrendingSource::fromCode)?.toSet()

internal fun Parameters.booleanOrNull(name: String): Boolean? =
    getAll(name)?.lastOrNull()?.parseBooleanFlag()

internal fun Parameters.isChecked(name: String): Boolean =
    booleanOrNull(name) == true

internal fun Parameters?.hasValue(name: String): Boolean =
    !this?.get(name).isNullOrBlank()
