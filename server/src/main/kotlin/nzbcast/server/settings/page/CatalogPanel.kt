package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.section
import nzbcast.server.catalog.Region
import nzbcast.server.catalog.TrendingSource
import nzbcast.server.parseEnabled
import nzbcast.server.settings.KEY_NZBCAST_ANIME_LIBRARY
import nzbcast.server.settings.KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_REGION
import nzbcast.server.settings.KEY_NZBCAST_TRENDING_SOURCES
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.REGION_CHOICES
import nzbcast.server.settings.TRENDING_SOURCE_CHOICES
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.clearKey
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.parseBooleanFlag
import nzbcast.server.settings.trendingSourcesOrNull

internal fun FlowContent.catalogPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    isChecked: (String) -> Boolean,
    validation: SettingsValidationResult?,
    active: Boolean,
) {
    val hasSavedTmdbToken = !savedValues[KEY_TMDB_READ_TOKEN].isNullOrBlank()
    val hasSavedOmdbKey = !savedValues[KEY_OMDB_API_KEY].isNullOrBlank()
    val clearOmdbKey = KEY_OMDB_API_KEY.clearKey()
    val matchArtworkLanguage = submittedForm?.booleanOrNull(KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE)
        ?: savedValues[KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE]?.parseBooleanFlag()
        ?: false
    val animeLibraryEnabled = submittedForm?.booleanOrNull(KEY_NZBCAST_ANIME_LIBRARY)
        ?: savedValues[KEY_NZBCAST_ANIME_LIBRARY].parseEnabled()
    val trendingSources = submittedForm?.trendingSourcesOrNull()
        ?: TrendingSource.fromSetting(savedValues[KEY_NZBCAST_TRENDING_SOURCES])

    div(SettingsHtml.Css.TAB_PANEL) {
        id = SettingsHtml.Id.panel(SettingsSection.CATALOG)
        attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.TABPANEL
        attributes[SettingsHtml.Attr.DATA_TAB_PANEL] = SettingsSection.CATALOG.id
        if (!active) attributes[SettingsHtml.Attr.HIDDEN] = ""

        section {
            h2 { +"Catalog & Metadata" }
            p(SettingsHtml.Css.MUTED) { +"Titles, artwork, and ratings from TMDB and OMDb." }
            div(SettingsHtml.Css.FIELDS) {
                secretField(
                    name = KEY_TMDB_READ_TOKEN,
                    label = "TMDB read access token",
                    hasSaved = hasSavedTmdbToken,
                    required = true,
                    hint = "From themoviedb.org: Settings, API, \"API Read Access Token\".",
                    errors = validation?.errorsForField(KEY_TMDB_READ_TOKEN).orEmpty(),
                    testAction = {
                        inlineTestAction(
                            buttonId = SettingsHtml.Id.TEST_TMDB,
                            testKind = SettingsHtml.Doc.TEST_KIND_TMDB,
                            resultId = SettingsHtml.Id.TEST_RESULT_TMDB,
                        )
                    },
                )
                secretField(
                    name = KEY_OMDB_API_KEY,
                    label = "OMDb API key",
                    hasSaved = hasSavedOmdbKey,
                    required = false,
                    hint = "Optional. Adds Rotten Tomatoes ratings.",
                    errors = validation?.errorsForField(KEY_OMDB_API_KEY).orEmpty(),
                    clearName = if (hasSavedOmdbKey) clearOmdbKey else null,
                    clearChecked = isChecked(clearOmdbKey),
                    testAction = {
                        inlineTestAction(
                            buttonId = SettingsHtml.Id.TEST_OMDB,
                            testKind = SettingsHtml.Doc.TEST_KIND_OMDB,
                            resultId = SettingsHtml.Id.TEST_RESULT_OMDB,
                        )
                    },
                )
                checkboxField(
                    name = KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE,
                    label = "Match TMDB title logos to audio language",
                    checked = matchArtworkLanguage,
                    hint = "Prefer title logos in your chosen audio language before falling back to English " +
                        "(no effect when Audio is Original language).",
                )
            }
        }

        section {
            h2 { +"Trending & Libraries" }
            p(SettingsHtml.Css.MUTED) {
                +"What is popular now, from the services you pick, as offered in your region."
            }
            div(SettingsHtml.Css.FIELDS) {
                selectField(
                    name = KEY_NZBCAST_REGION,
                    label = "Region",
                    selectedValue = Region.fromSetting(scalar(KEY_NZBCAST_REGION)).code,
                    choices = REGION_CHOICES,
                    errors = validation?.errorsForField(KEY_NZBCAST_REGION).orEmpty(),
                )
                checkboxGroupField(
                    name = KEY_NZBCAST_TRENDING_SOURCES,
                    label = "Services",
                    selectedValues = trendingSources.map { it.code }.toSet(),
                    choices = TRENDING_SOURCE_CHOICES,
                    errors = validation?.errorsForField(KEY_NZBCAST_TRENDING_SOURCES).orEmpty(),
                )
                checkboxField(
                    name = KEY_NZBCAST_ANIME_LIBRARY,
                    label = "Show separate Anime library",
                    checked = animeLibraryEnabled,
                    hint = "When off, anime shows appear under Shows instead of their own library.",
                )
            }
        }
    }
}
