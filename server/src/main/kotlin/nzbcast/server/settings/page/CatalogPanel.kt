package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.p
import nzbcast.server.catalog.Region
import nzbcast.server.catalog.TrendingSource
import nzbcast.server.parseEnabled
import nzbcast.server.settings.KEY_NZBCAST_ANIME_LIBRARY
import nzbcast.server.settings.KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_REGION
import nzbcast.server.settings.KEY_NZBCAST_SEASONAL_ANIME
import nzbcast.server.settings.KEY_NZBCAST_TRENDING_SOURCES
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.REGION_CHOICES
import nzbcast.server.settings.TRENDING_SOURCE_CHOICES
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.clearKey
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.hasValue
import nzbcast.server.settings.parseBooleanFlag
import nzbcast.server.settings.trendingSourcesOrNull

internal fun FlowContent.catalogPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    isChecked: (String) -> Boolean,
    validation: SettingsValidationResult?,
) {
    val hasSavedTmdbToken = !savedValues[KEY_TMDB_READ_TOKEN].isNullOrBlank()
    val hasSavedOmdbKey = !savedValues[KEY_OMDB_API_KEY].isNullOrBlank()
    val clearOmdbKey = KEY_OMDB_API_KEY.clearKey()
    val matchArtworkLanguage = submittedForm?.booleanOrNull(KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE)
        ?: savedValues[KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE]?.parseBooleanFlag()
        ?: false
    val animeLibraryEnabled = submittedForm?.booleanOrNull(KEY_NZBCAST_ANIME_LIBRARY)
        ?: savedValues[KEY_NZBCAST_ANIME_LIBRARY].parseEnabled()
    val seasonalAnimeEnabled = submittedForm?.booleanOrNull(KEY_NZBCAST_SEASONAL_ANIME)
        ?: savedValues[KEY_NZBCAST_SEASONAL_ANIME]?.parseBooleanFlag()
        ?: false
    val trendingSources = submittedForm?.trendingSourcesOrNull()
        ?: TrendingSource.fromSetting(savedValues[KEY_NZBCAST_TRENDING_SOURCES])

    settingsCard(
        section = SettingsSection.CATALOG,
        title = "Catalog & Metadata",
        description = "Titles, artwork, and ratings from TMDB and OMDb.",
    ) {
        div(SettingsHtml.Css.FIELDS) {
            secretField(
                name = KEY_TMDB_READ_TOKEN,
                label = "TMDB read access token",
                hasSaved = hasSavedTmdbToken,
                required = true,
                reenterRequired = submittedForm.hasValue(KEY_TMDB_READ_TOKEN),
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
                reenterRequired = submittedForm.hasValue(KEY_OMDB_API_KEY),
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

        div(SettingsHtml.Css.SUBSECTION) {
            h3 { +"Trending & Libraries" }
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
                checkboxField(
                    name = KEY_NZBCAST_SEASONAL_ANIME,
                    label = "Use seasonal numbering for anime",
                    checked = seasonalAnimeEnabled,
                    hint = "Split single-season anime into TV seasons using TMDB episode groups when available.",
                )
            }
        }
    }
}
