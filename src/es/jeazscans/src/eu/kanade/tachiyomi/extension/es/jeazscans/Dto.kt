package eu.kanade.tachiyomi.extension.es.jeazscans

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ChaptersResponse(
    val chapters: List<ChapterItem>,
)

@Serializable
class ChapterItem(
    val number: String,
    val title: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("is_locked") val isLocked: Boolean = false,
)
