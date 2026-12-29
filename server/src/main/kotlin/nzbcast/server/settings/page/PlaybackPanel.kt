package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.FlowContent
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.summary
import nzbcast.server.parseEnabled
import nzbcast.server.settings.AUDIO_LANGUAGE_CHOICES
import nzbcast.server.settings.KEY_NZBCAST_CLAMP_RELEASE_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_EXTERNAL_SEGMENTS
import nzbcast.server.settings.KEY_NZBCAST_FALLBACK_OUTRO
import nzbcast.server.settings.KEY_NZBCAST_HIDE_PLAYED_IN_LATEST
import nzbcast.server.settings.KEY_NZBCAST_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_MAX_QUALITY
import nzbcast.server.settings.KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY
import nzbcast.server.settings.KEY_NZBCAST_PLAYABILITY_CHECK
import nzbcast.server.settings.KEY_NZBCAST_PREFER_HEARING_IMPAIRED
import nzbcast.server.settings.KEY_NZBCAST_PREWARM_NEXT_EPISODE
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLES
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLE_LANGUAGE
import nzbcast.server.settings.MAX_QUALITY_CHOICES
import nzbcast.server.settings.SUBTITLE_LANGUAGE_CHOICES
import nzbcast.server.settings.SUBTITLE_MODE_CHOICES
import nzbcast.server.settings.TuningSetting
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.parseBooleanFlag
import nzbcast.server.sources.MaxQuality

internal fun FlowContent.playbackPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    validation: SettingsValidationResult?,
    active: Boolean,
) {
    val preferHearingImpaired = submittedForm?.booleanOrNull(KEY_NZBCAST_PREFER_HEARING_IMPAIRED)
        ?: savedValues[KEY_NZBCAST_PREFER_HEARING_IMPAIRED]?.parseBooleanFlag()
        ?: false
    val nextEpisodeAutoPlay = submittedForm?.booleanOrNull(KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY)
        ?: savedValues[KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY].parseEnabled()
    val hidePlayedInLatest = submittedForm?.booleanOrNull(KEY_NZBCAST_HIDE_PLAYED_IN_LATEST)
        ?: savedValues[KEY_NZBCAST_HIDE_PLAYED_IN_LATEST].parseEnabled()
    val prewarmNextEpisode = submittedForm?.booleanOrNull(KEY_NZBCAST_PREWARM_NEXT_EPISODE)
        ?: savedValues[KEY_NZBCAST_PREWARM_NEXT_EPISODE].parseEnabled()
    val clampReleaseGroups = submittedForm?.booleanOrNull(KEY_NZBCAST_CLAMP_RELEASE_GROUPS)
        ?: savedValues[KEY_NZBCAST_CLAMP_RELEASE_GROUPS].parseEnabled()
    val playabilityCheck = submittedForm?.booleanOrNull(KEY_NZBCAST_PLAYABILITY_CHECK)
        ?: savedValues[KEY_NZBCAST_PLAYABILITY_CHECK].parseEnabled()
    val externalSegments = submittedForm?.booleanOrNull(KEY_NZBCAST_EXTERNAL_SEGMENTS)
        ?: savedValues[KEY_NZBCAST_EXTERNAL_SEGMENTS].parseEnabled()
    val fallbackOutro = submittedForm?.booleanOrNull(KEY_NZBCAST_FALLBACK_OUTRO)
        ?: savedValues[KEY_NZBCAST_FALLBACK_OUTRO].parseEnabled()
    val hasTuningErrors = validation != null && TuningSetting.entries.any { setting ->
        validation.errorsForField(setting.key).isNotEmpty()
    }

    div(SettingsHtml.Css.TAB_PANEL) {
        id = SettingsHtml.Id.panel(SettingsSection.PLAYBACK)
        attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.TABPANEL
        attributes[SettingsHtml.Attr.DATA_TAB_PANEL] = SettingsSection.PLAYBACK.id
        if (!active) attributes[SettingsHtml.Attr.HIDDEN] = ""

        section {
            h2 { +"Languages & Quality" }
            p(SettingsHtml.Css.MUTED) {
                +"Audio preference also picks releases dubbed in that language. Subtitles show whenever the audio "
                +"is in another language. Releases at or below max quality rank highest."
            }
            div(SettingsHtml.Css.FIELDS) {
                selectField(
                    name = KEY_NZBCAST_LANGUAGE,
                    label = "Audio",
                    selectedValue = scalar(KEY_NZBCAST_LANGUAGE),
                    choices = AUDIO_LANGUAGE_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_LANGUAGE).orEmpty(),
                )
                selectField(
                    name = KEY_NZBCAST_SUBTITLE_LANGUAGE,
                    label = "Subtitles in",
                    selectedValue = scalar(KEY_NZBCAST_SUBTITLE_LANGUAGE),
                    choices = SUBTITLE_LANGUAGE_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_SUBTITLE_LANGUAGE).orEmpty(),
                )
                selectField(
                    name = KEY_NZBCAST_SUBTITLES,
                    label = "Show subtitles",
                    selectedValue = scalar(KEY_NZBCAST_SUBTITLES),
                    choices = SUBTITLE_MODE_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_SUBTITLES).orEmpty(),
                )
                selectField(
                    name = KEY_NZBCAST_MAX_QUALITY,
                    label = "Max video quality",
                    selectedValue = MaxQuality.fromSetting(scalar(KEY_NZBCAST_MAX_QUALITY)).code,
                    choices = MAX_QUALITY_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_MAX_QUALITY).orEmpty(),
                )
                checkboxField(
                    name = KEY_NZBCAST_PREFER_HEARING_IMPAIRED,
                    label = "Prefer hearing-impaired (SDH/CC) subtitles",
                    checked = preferHearingImpaired,
                    hint = "Pick SDH or closed-caption tracks ahead of standard dialogue subtitles when available.",
                )
            }
        }

        section {
            h2 { +"Automation & Skipping" }
            p(SettingsHtml.Css.MUTED) {
                +"Background helpers and intro/outro skip detection during playback."
            }
            div(SettingsHtml.Css.FIELDS) {
                checkboxField(
                    name = KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY,
                    label = "Auto-play next episode",
                    checked = nextEpisodeAutoPlay,
                    hint = "Queue and start the next episode automatically in Jellyfin apps. " +
                        "Synced with client settings.",
                )
                checkboxField(
                    name = KEY_NZBCAST_HIDE_PLAYED_IN_LATEST,
                    label = "Hide played titles in Latest",
                    checked = hidePlayedInLatest,
                    hint = "Filter already-watched titles out of the Latest row. Synced with client settings.",
                )
                checkboxField(
                    name = KEY_NZBCAST_PREWARM_NEXT_EPISODE,
                    label = "Pre-warm next episode search",
                    checked = prewarmNextEpisode,
                    hint = "Search indexers for the next episode near the end of playback so auto-play starts faster.",
                )
                checkboxField(
                    name = KEY_NZBCAST_CLAMP_RELEASE_GROUPS,
                    label = "Keep series on the same release group",
                    checked = clampReleaseGroups,
                    hint = "Prefer releases from the group that played the last finished episode of a show.",
                )
                checkboxField(
                    name = KEY_NZBCAST_PLAYABILITY_CHECK,
                    label = "Check trending titles for playability in the background",
                    checked = playabilityCheck,
                    hint = "Runs daily to hide dead trending titles. Disable to save indexer API and NZB hits.",
                )
                checkboxField(
                    name = KEY_NZBCAST_EXTERNAL_SEGMENTS,
                    label = "Look up intro and outro timestamps online",
                    checked = externalSegments,
                    hint = "Query IntroDB and AniSkip when a release lacks named chapter markers.",
                )
                checkboxField(
                    name = KEY_NZBCAST_FALLBACK_OUTRO,
                    label = "Fall back to last 10% for skip credits",
                    checked = fallbackOutro,
                    hint = "Offer a Skip Credits marker near the end when no outro chapter or timestamp is found.",
                )
            }
        }

        section {
            details {
                if (hasTuningErrors) open = true
                summary { +"Advanced tuning" }
                p(SettingsHtml.Css.MUTED) {
                    +"Defaults work for most setups. Leave a field blank to use its default."
                }
                div(SettingsHtml.Css.FIELDS) {
                    for (setting in TuningSetting.entries) {
                        textField(
                            name = setting.key,
                            label = setting.fieldLabel,
                            value = scalar(setting.key),
                            placeholder = setting.default.toString(),
                            hint = setting.hint,
                            columns = 3,
                            numeric = true,
                            errors = validation?.errorsForField(setting.key).orEmpty(),
                        )
                    }
                }
            }
        }
    }
}
