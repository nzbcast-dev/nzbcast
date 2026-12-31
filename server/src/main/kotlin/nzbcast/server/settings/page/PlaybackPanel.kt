package nzbcast.server.settings.page

import io.ktor.http.Parameters
import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.p
import nzbcast.server.parseEnabled
import nzbcast.server.settings.AUDIO_LANGUAGE_CHOICES
import nzbcast.server.settings.CODEC_PREFERENCE_CHOICES
import nzbcast.server.settings.HDR_PREFERENCE_CHOICES
import nzbcast.server.settings.KEY_NZBCAST_BLOCKED_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_CLAMP_RELEASE_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_CODEC_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_EXTERNAL_SEGMENTS
import nzbcast.server.settings.KEY_NZBCAST_FALLBACK_OUTRO
import nzbcast.server.settings.KEY_NZBCAST_HDR_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_HIDE_PLAYED_IN_LATEST
import nzbcast.server.settings.KEY_NZBCAST_LANGUAGE
import nzbcast.server.settings.KEY_NZBCAST_MAX_AGE_DAYS
import nzbcast.server.settings.KEY_NZBCAST_MAX_QUALITY
import nzbcast.server.settings.KEY_NZBCAST_MAX_SIZE_GB
import nzbcast.server.settings.KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY
import nzbcast.server.settings.KEY_NZBCAST_PLAYABILITY_CHECK
import nzbcast.server.settings.KEY_NZBCAST_PREFERRED_GROUPS
import nzbcast.server.settings.KEY_NZBCAST_PREFER_HEARING_IMPAIRED
import nzbcast.server.settings.KEY_NZBCAST_PREWARM_NEXT_EPISODE
import nzbcast.server.settings.KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS
import nzbcast.server.settings.KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS
import nzbcast.server.settings.KEY_NZBCAST_REMUX_PREFERENCE
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLES
import nzbcast.server.settings.KEY_NZBCAST_SUBTITLE_LANGUAGE
import nzbcast.server.settings.MAX_AGE_CAP_DAYS
import nzbcast.server.settings.MAX_QUALITY_CHOICES
import nzbcast.server.settings.MAX_SIZE_CAP_GB
import nzbcast.server.settings.MIN_AGE_CAP_DAYS
import nzbcast.server.settings.MIN_SIZE_CAP_GB
import nzbcast.server.settings.REMUX_PREFERENCE_CHOICES
import nzbcast.server.settings.SUBTITLE_LANGUAGE_CHOICES
import nzbcast.server.settings.SUBTITLE_MODE_CHOICES
import nzbcast.server.settings.TuningSetting
import nzbcast.server.settings.booleanOrNull
import nzbcast.server.settings.form.SettingsValidationResult
import nzbcast.server.settings.parseBooleanFlag
import nzbcast.server.sources.CodecPreference
import nzbcast.server.sources.HdrPreference
import nzbcast.server.sources.MaxQuality
import nzbcast.server.sources.RemuxPreference

private const val TUNING_FIRST_ROW_FIELDS = 3

internal fun FlowContent.playbackPanel(
    savedValues: Map<String, String>,
    submittedForm: Parameters?,
    scalar: (String) -> String,
    validation: SettingsValidationResult?,
) {
    val preferHearingImpaired = submittedForm?.booleanOrNull(KEY_NZBCAST_PREFER_HEARING_IMPAIRED)
        ?: savedValues[KEY_NZBCAST_PREFER_HEARING_IMPAIRED]?.parseBooleanFlag()
        ?: false
    val nextEpisodeAutoPlay = submittedForm?.booleanOrNull(KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY)
        ?: savedValues[KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY].parseEnabled()
    val hidePlayedInLatest = submittedForm?.booleanOrNull(KEY_NZBCAST_HIDE_PLAYED_IN_LATEST)
        ?: savedValues[KEY_NZBCAST_HIDE_PLAYED_IN_LATEST].parseEnabled()
    val rememberAudioSelections = submittedForm?.booleanOrNull(KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS)
        ?: savedValues[KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS].parseEnabled()
    val rememberSubtitleSelections = submittedForm?.booleanOrNull(KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS)
        ?: savedValues[KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS].parseEnabled()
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

    settingsCard(
        section = SettingsSection.PLAYBACK,
        title = "Playback & Ranking",
        description = "Audio and subtitle defaults, release selection order, automation helpers, and tuning.",
    ) {
        div(SettingsHtml.Css.FIELDS) {
            selectField(
                name = KEY_NZBCAST_LANGUAGE,
                label = "Audio",
                selectedValue = scalar(KEY_NZBCAST_LANGUAGE),
                choices = AUDIO_LANGUAGE_CHOICES,
                columns = 2,
                errors = validation?.errorsForField(KEY_NZBCAST_LANGUAGE).orEmpty(),
            )
            selectField(
                name = KEY_NZBCAST_SUBTITLE_LANGUAGE,
                label = "Subtitles in",
                selectedValue = scalar(KEY_NZBCAST_SUBTITLE_LANGUAGE),
                choices = SUBTITLE_LANGUAGE_CHOICES,
                columns = 2,
                errors = validation?.errorsForField(KEY_NZBCAST_SUBTITLE_LANGUAGE).orEmpty(),
            )
            selectField(
                name = KEY_NZBCAST_SUBTITLES,
                label = "Show subtitles",
                selectedValue = scalar(KEY_NZBCAST_SUBTITLES),
                choices = SUBTITLE_MODE_CHOICES,
                columns = 2,
                errors = validation?.errorsForField(KEY_NZBCAST_SUBTITLES).orEmpty(),
            )
            checkboxField(
                name = KEY_NZBCAST_PREFER_HEARING_IMPAIRED,
                label = "Prefer hearing-impaired (SDH/CC) subtitles",
                checked = preferHearingImpaired,
                hint = "Pick SDH or closed-caption tracks ahead of standard dialogue subtitles when available.",
            )
        }

        div(SettingsHtml.Css.SUBSECTION) {
            h3 { +"Release Ranking" }
            p(SettingsHtml.Css.MUTED) {
                +"Releases are ordered by resolution, then size and age caps, HDR, REMUX, codec, and "
                +"preferred groups. Releases over a cap rank below others of the same resolution. Blocked groups are "
                +"skipped."
            }
            div(SettingsHtml.Css.FIELDS) {
                selectField(
                    name = KEY_NZBCAST_MAX_QUALITY,
                    label = "Max video quality",
                    selectedValue = MaxQuality.fromSetting(scalar(KEY_NZBCAST_MAX_QUALITY)).code,
                    choices = MAX_QUALITY_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_MAX_QUALITY).orEmpty(),
                )
                selectField(
                    name = KEY_NZBCAST_HDR_PREFERENCE,
                    label = "HDR / Dolby Vision",
                    selectedValue = HdrPreference.fromSetting(scalar(KEY_NZBCAST_HDR_PREFERENCE)).code,
                    choices = HDR_PREFERENCE_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_HDR_PREFERENCE).orEmpty(),
                )
                selectField(
                    name = KEY_NZBCAST_REMUX_PREFERENCE,
                    label = "REMUX",
                    selectedValue = RemuxPreference.fromSetting(scalar(KEY_NZBCAST_REMUX_PREFERENCE)).code,
                    choices = REMUX_PREFERENCE_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_REMUX_PREFERENCE).orEmpty(),
                )
                selectField(
                    name = KEY_NZBCAST_CODEC_PREFERENCE,
                    label = "Video codec",
                    selectedValue = CodecPreference.fromSetting(scalar(KEY_NZBCAST_CODEC_PREFERENCE)).code,
                    choices = CODEC_PREFERENCE_CHOICES,
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_CODEC_PREFERENCE).orEmpty(),
                )
                textField(
                    name = KEY_NZBCAST_MAX_SIZE_GB,
                    label = "Max release size (GB)",
                    value = scalar(KEY_NZBCAST_MAX_SIZE_GB),
                    placeholder = "No limit",
                    hint = "Soft cap: larger releases rank below smaller ones of the same resolution " +
                        "($MIN_SIZE_CAP_GB to $MAX_SIZE_CAP_GB).",
                    columns = 3,
                    numeric = true,
                    errors = validation?.errorsForField(KEY_NZBCAST_MAX_SIZE_GB).orEmpty(),
                )
                textField(
                    name = KEY_NZBCAST_MAX_AGE_DAYS,
                    label = "Max release age (days)",
                    value = scalar(KEY_NZBCAST_MAX_AGE_DAYS),
                    placeholder = "No limit",
                    hint = "Soft cap: older releases rank below newer ones of the same resolution " +
                        "($MIN_AGE_CAP_DAYS to $MAX_AGE_CAP_DAYS).",
                    columns = 3,
                    numeric = true,
                    errors = validation?.errorsForField(KEY_NZBCAST_MAX_AGE_DAYS).orEmpty(),
                )
                textField(
                    name = KEY_NZBCAST_PREFERRED_GROUPS,
                    label = "Preferred release groups",
                    value = scalar(KEY_NZBCAST_PREFERRED_GROUPS),
                    placeholder = "GroupA, GroupB",
                    hint = "Comma-separated. Ranked in order after quality and format.",
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_PREFERRED_GROUPS).orEmpty(),
                )
                textField(
                    name = KEY_NZBCAST_BLOCKED_GROUPS,
                    label = "Blocked release groups",
                    value = scalar(KEY_NZBCAST_BLOCKED_GROUPS),
                    placeholder = "GroupC, GroupD",
                    hint = "Comma-separated. Excluded from search results.",
                    columns = 3,
                    errors = validation?.errorsForField(KEY_NZBCAST_BLOCKED_GROUPS).orEmpty(),
                )
            }
        }

        div(SettingsHtml.Css.SUBSECTION) {
            h3 { +"Automation & Skipping" }
            p(SettingsHtml.Css.MUTED) {
                +"Background helpers and intro/outro skip detection during playback."
            }
            div(SettingsHtml.Css.AUTOMATION_GRID) {
                checkboxCardField(
                    name = KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY,
                    label = "Auto-play next episode",
                    checked = nextEpisodeAutoPlay,
                    hint = "Queue and start the next episode automatically in Jellyfin apps. " +
                        "Synced with client settings.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_HIDE_PLAYED_IN_LATEST,
                    label = "Hide played titles in Latest",
                    checked = hidePlayedInLatest,
                    hint = "Filter already-watched titles out of the Latest row. Synced with client settings.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS,
                    label = "Remember audio track per series",
                    checked = rememberAudioSelections,
                    hint = "Keep a show on the audio language you switched to (such as a dub). " +
                        "Synced with client settings.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS,
                    label = "Remember subtitle track per series",
                    checked = rememberSubtitleSelections,
                    hint = "Keep a show on the subtitle track or off setting you switched to. " +
                        "Synced with client settings.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_PREWARM_NEXT_EPISODE,
                    label = "Pre-warm next episode search",
                    checked = prewarmNextEpisode,
                    hint = "Search indexers for the next episode near the end of playback so auto-play starts faster.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_CLAMP_RELEASE_GROUPS,
                    label = "Keep series on the same release group",
                    checked = clampReleaseGroups,
                    hint = "Prefer releases from the group that played the last finished episode of a show.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_PLAYABILITY_CHECK,
                    label = "Check trending titles for playability in the background",
                    checked = playabilityCheck,
                    hint = "Runs daily to hide dead trending titles. Disable to save indexer API and NZB hits.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_EXTERNAL_SEGMENTS,
                    label = "Look up intro and outro timestamps online",
                    checked = externalSegments,
                    hint = "Query IntroDB and AniSkip when an episode lacks named chapter markers.",
                )
                checkboxCardField(
                    name = KEY_NZBCAST_FALLBACK_OUTRO,
                    label = "Fall back to last 10% for skip credits",
                    checked = fallbackOutro,
                    hint = "Offer a Skip Credits marker near the end of episodes when no outro chapter or " +
                        "timestamp is found.",
                )
            }
        }

        subGroup(
            title = "Advanced tuning (${TuningSetting.entries.size})",
            description = "Defaults work for most setups. Leave a field blank to use its default.",
            open = hasTuningErrors,
        ) {
            div(SettingsHtml.Css.FIELDS) {
                for ([index, setting] in TuningSetting.entries.withIndex()) {
                    val columns = if (index < TUNING_FIRST_ROW_FIELDS) 2 else 3
                    textField(
                        name = setting.key,
                        label = setting.fieldLabel,
                        value = scalar(setting.key),
                        placeholder = setting.default.toString(),
                        hint = setting.hint,
                        columns = columns,
                        numeric = true,
                        errors = validation?.errorsForField(setting.key).orEmpty(),
                    )
                }
            }
        }
    }
}
