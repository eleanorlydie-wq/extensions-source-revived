package eu.kanade.tachiyomi.extension.en.manhuatop

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable

@Serializable
class DiscoveryDto(
    val items: List<CardDto>,
    val hasMore: Boolean,
)

@Serializable
class CardDto(
    private val title: String,
    private val path: String,
    private val thumbnail: String? = null,
    private val status: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = path
        title = this@CardDto.title
        thumbnail_url = thumbnail
        status = when (this@CardDto.status) {
            "on-going" -> SManga.ONGOING
            "end" -> SManga.COMPLETED
            "on-hold" -> SManga.ON_HIATUS
            "canceled" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class ChaptersDto(
    val items: List<ChapterDto>,
    val hasMore: Boolean,
    val total: Int,
)

@Serializable
class ChapterDto(
    val title: String,
    val extra: String? = null,
    val date: String? = null,
    val path: String? = null,
)

@Serializable
class ContentDto(
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val url: String,
)

@Serializable
class GenresDto(
    val terms: List<TermDto>,
    val hasMore: Boolean,
)

@Serializable
class TermDto(
    val id: String,
    val name: String,
    val count: Int,
)
