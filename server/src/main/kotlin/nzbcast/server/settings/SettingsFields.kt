package nzbcast.server.settings

import nzbcast.server.catalog.Region
import nzbcast.server.catalog.TrendingSource
import nzbcast.server.sources.CodecPreference
import nzbcast.server.sources.HdrPreference
import nzbcast.server.sources.Language
import nzbcast.server.sources.MaxQuality
import nzbcast.server.sources.RemuxPreference

internal val AUDIO_LANGUAGE_CHOICES: List<Pair<String, String>> =
    listOf("" to "Original language") + Language.entries.map { it.code to it.label }

internal val SUBTITLE_LANGUAGE_CHOICES: List<Pair<String, String>> =
    listOf("" to "Same as audio (or English)") + Language.entries.map { it.code to it.label }

internal val SUBTITLE_MODE_CHOICES: List<Pair<String, String>> = listOf(
    "" to "When the audio is in another language",
    ALWAYS_SUBTITLE_MODE to "Always",
)

internal val MAX_QUALITY_CHOICES: List<Pair<String, String>> = MaxQuality.entries.map { quality ->
    val label = if (quality == MaxQuality.DEFAULT) "${quality.label} (default)" else quality.label
    quality.code to label
}

internal val HDR_PREFERENCE_CHOICES: List<Pair<String, String>> = HdrPreference.entries.map { it.code to it.label }

internal val REMUX_PREFERENCE_CHOICES: List<Pair<String, String>> = RemuxPreference.entries.map { it.code to it.label }

internal val CODEC_PREFERENCE_CHOICES: List<Pair<String, String>> = CodecPreference.entries.map { it.code to it.label }

internal val REGION_CHOICES: List<Pair<String, String>> = Region.entries.map { it.code to it.label }

internal val TRENDING_SOURCE_CHOICES: List<Pair<String, String>> = TrendingSource.entries.map { it.code to it.label }
