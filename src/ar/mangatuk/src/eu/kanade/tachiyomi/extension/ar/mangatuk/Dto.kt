package eu.kanade.tachiyomi.extension.ar.mangatuk

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesListDto(
    val data: List<SeriesDto>,
    val total: Int,
)

@Serializable
class SeriesDto(
    val slug: String,
    private val title: String,
    private val associatedNames: String? = null,
    private val description: String? = null,
    private val author: String? = null,
    private val status: String? = null,
    private val type: String? = null,
    private val coverImage: String? = null,
    private val genres: List<GenreDto> = emptyList(),
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga() = SManga.create().apply {
        // Same format as before the site moved, to keep saved entries
        url = "/manga/$slug/"
        title = this@SeriesDto.title
        thumbnail_url = coverImage
        author = this@SeriesDto.author
        genre = (listOfNotNull(TYPES[type]) + genres.map { it.name }).joinToString()
        description = buildString {
            append(this@SeriesDto.description.orEmpty())
            if (!associatedNames.isNullOrBlank()) {
                append("\n\nأسماء أخرى:\n", associatedNames)
            }
        }.trim()
        status = when (this@SeriesDto.status) {
            "ongoing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            "hiatus" -> SManga.ON_HIATUS
            "cancelled" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }

    companion object {
        private val TYPES = mapOf(
            "manga" to "مانجا",
            "manhwa" to "مانهوا",
            "manhua" to "مانها",
        )
    }
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ChapterDto(
    val id: String,
    val slug: String,
    private val number: String,
    private val title: String? = null,
    private val publishedAt: String? = null,
    private val coinAccess: CoinAccessDto? = null,
) {
    val isLocked get() = coinAccess?.locked == true

    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        // Same format as before the site moved, to keep the reading history
        url = "https://mangatuk.com/manga/$mangaSlug/${this@ChapterDto.slug}/?style=list"
        name = buildString {
            append("الفصل ", number)
            if (!title.isNullOrBlank()) append(" - ", title)
        }
        chapter_number = number.toFloatOrNull() ?: -1f
        date_upload = publishedAt?.let(Instant::parseOrNull)?.toEpochMilliseconds() ?: 0L
    }
}

@Serializable
class CoinAccessDto(
    val locked: Boolean = false,
)

@Serializable
class PageDto(
    val number: Int,
    val imageUrl: String,
)
