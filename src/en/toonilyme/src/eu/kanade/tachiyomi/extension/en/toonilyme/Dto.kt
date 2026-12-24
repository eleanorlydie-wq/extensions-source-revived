package eu.kanade.tachiyomi.extension.en.toonilyme

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
class DataDto<T>(
    val data: T,
)

@Serializable
class SearchDto(
    val items: List<SearchItemDto>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    @SerialName("has_next") val hasNext: Boolean = false,
)

@Serializable
class SearchItemDto(
    private val name: String,
    private val slug: String,
    private val cover: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/$slug"
        title = name
        thumbnail_url = cover
    }
}

@Serializable
class TitlePropsDto(
    val initialManga: TitleDto?,
)

@Serializable
class TitleDto(
    val id: String,
    val slug: String,
    private val name: String,
    private val cover: String? = null,
    private val summary: String? = null,
    private val status: String? = null,
    private val altNames: List<NameDto>? = null,
    private val authors: List<NameDto>? = null,
    private val artists: List<NameDto>? = null,
    private val genres: List<NameDto>? = null,
) {
    fun toSManga() = SManga.create().apply {
        title = name
        thumbnail_url = cover
        author = authors.toNames()
        artist = artists.toNames()
        genre = genres.toNames()
        description = buildString {
            summary?.let { append(it.trim()) }
            altNames.toNames()?.let {
                if (isNotEmpty()) append("\n\n")
                append("Alt name(s): $it")
            }
        }
        status = when (this@TitleDto.status?.lowercase()) {
            "ongoing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            "hiatus" -> SManga.ON_HIATUS
            "cancelled" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }

    private fun List<NameDto>?.toNames(): String? = orEmpty().joinToString { it.name }.ifEmpty { null }
}

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val name: String,
    private val slug: String,
    @SerialName("updated_at") private val updatedAt: String? = null,
) {
    fun toSChapter(titleSlug: String) = SChapter.create().apply {
        url = "/$titleSlug/$slug"
        name = this@ChapterDto.name
        date_upload = dateFormat.tryParse(updatedAt)
    }
}

@Serializable
class ChapterPropsDto(
    val initialChapter: ChapterPagesDto?,
)

@Serializable
class ChapterPagesDto(
    private val images: List<String> = emptyList(),
    private val pages: List<ImageDto> = emptyList(),
) {
    val imageUrls: List<String>
        get() = images.ifEmpty { pages.map { it.url } }
}

@Serializable
class ImageDto(
    val url: String,
)

private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}
