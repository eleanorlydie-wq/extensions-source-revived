package eu.kanade.tachiyomi.extension.es.skymangas

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
class DataDto<T>(
    val data: T,
)

@Serializable
class PagedDto<T>(
    val data: List<T>,
    private val meta: MetaDto,
) {
    fun hasNextPage() = meta.page < meta.totalPages
}

@Serializable
class MetaDto(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class MangaDto(
    private val title: String,
    private val slug: String,
    private val coverUrl: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/manhua/$slug"
        title = this@MangaDto.title
        thumbnail_url = coverUrl?.let { "$API_HOST$it" }
    }
}

@Serializable
class DetailsDto(
    val id: String,
    val slug: String,
    private val title: String,
    private val titleAlt: String? = null,
    private val titleOriginal: String? = null,
    private val synopsis: String? = null,
    private val coverUrl: String? = null,
    private val statusId: Int? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val originationName: String? = null,
    private val genres: List<NameDto> = emptyList(),
    private val tags: List<NameDto> = emptyList(),
) {
    fun toSManga() = SManga.create().apply {
        url = "/manhua/$slug"
        title = this@DetailsDto.title
        thumbnail_url = coverUrl?.let { "$API_HOST$it" }
        author = this@DetailsDto.author
        artist = this@DetailsDto.artist
        genre = (listOfNotNull(originationName) + genres.map { it.name } + tags.map { it.name }).distinct().joinToString()
        status = when (statusId) {
            1 -> SManga.ONGOING
            2 -> SManga.COMPLETED
            3 -> SManga.ON_HIATUS
            4 -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
        description = buildString {
            synopsis?.let { append(it.trim()) }
            val altTitles = (listOfNotNull(titleOriginal) + titleAlt.orEmpty().lines())
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != this@DetailsDto.title }
                .distinct()
            if (altTitles.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Títulos alternativos:\n")
                append(altTitles.joinToString("\n") { "- $it" })
            }
        }
    }
}

@Serializable
class NameDto(
    val name: String,
)

@Serializable
class ChapterDto(
    private val chapterNumber: Double,
    private val title: String? = null,
    private val publishedAt: String? = null,
    private val groupNames: String? = null,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val number = chapterNumber.toString().removeSuffix(".0")
        url = "/leer/$mangaSlug/$number"
        name = "Cap. $number" + title?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
        chapter_number = chapterNumber.toFloat()
        scanlator = groupNames
        date_upload = dateFormat.tryParse(publishedAt)
    }
}

@Serializable
class PageListDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val pageNumber: Int,
    val imageUrl: String,
)

const val API_HOST = "https://api.skymangas.com"

private val dateFormat by lazy {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
}
