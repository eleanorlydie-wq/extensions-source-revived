package eu.kanade.tachiyomi.extension.es.emperorscan

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** What the site puts as JSON into `script[data-page=app]` of every page. */
@Serializable
class PageData<T>(val component: String, val props: T)

@Serializable
class ListProps(val series: List<EntryDto>, val pagination: PaginationDto)

@Serializable
class PaginationDto(val next: String? = null)

@Serializable
class EntryDto(
    private val url: String,
    private val title: String,
    private val cover: String? = null,
    @SerialName("cover_srcset") private val coverSrcset: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = this@EntryDto.url
        title = this@EntryDto.title
        // the last one is the widest
        thumbnail_url = coverSrcset?.substringAfterLast(", ")?.substringBefore(" ")?.ifEmpty { null } ?: cover
    }
}

@Serializable
class NameDto(val name: String, val slug: String = "")

@Serializable
class HomeProps(val genres: List<NameDto> = emptyList())

@Serializable
class SeriesProps(
    val series: SeriesDto,
    val chapters: List<ChapterDto> = emptyList(),
    @SerialName("chapters_pagination") val pagination: ChapterPaginationDto,
)

@Serializable
class SeriesDto(
    val url: String,
    private val title: String,
    private val type: String? = null,
    private val status: String? = null,
    @SerialName("cover_canonical") private val cover: String? = null,
    @SerialName("alt_titles") private val altTitles: List<String> = emptyList(),
    private val synopsis: String? = null,
    private val genres: List<NameDto> = emptyList(),
    private val authors: List<NameDto> = emptyList(),
    private val artists: List<NameDto> = emptyList(),
) {
    fun toSManga(altName: String) = SManga.create().apply {
        title = this@SeriesDto.title
        thumbnail_url = cover
        author = authors.joinToString { it.name }.ifEmpty { null }
        artist = artists.joinToString { it.name }.ifEmpty { null }
        genre = (this@SeriesDto.genres.map { it.name } + listOfNotNull(type?.replaceFirstChar(Char::uppercase)))
            .distinctBy(String::lowercase)
            .joinToString()
        description = listOfNotNull(
            synopsis?.trim(),
            altTitles.joinToString().ifEmpty { null }?.let { "$altName $it" },
        ).joinToString("\n\n")
        status = when (this@SeriesDto.status) {
            "ongoing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            "hiatus" -> SManga.ON_HIATUS
            "cancelled" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class ChapterPaginationDto(val last: Int = 1)

@Serializable
class ChapterListDto(val items: List<ChapterDto>)

@Serializable
class ChapterDto(
    val slug: String,
    val label: String,
    val locked: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("published_label") val publishedLabel: String? = null,
)

@Serializable
class ReaderProps(
    val pages: List<ImageDto> = emptyList(),
    /** Sizes of the pages that are not in [pages]. */
    val dims: List<JsonElement> = emptyList(),
)

@Serializable
class ImageDto(
    private val src: String? = null,
    private val srcset: String = "",
) {
    val url get() = src ?: srcset.substringAfterLast(", ").substringBefore(" ")
}
