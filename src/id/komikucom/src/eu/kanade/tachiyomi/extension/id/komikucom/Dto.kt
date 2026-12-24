package eu.kanade.tachiyomi.extension.id.komikucom

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
class ComicListDto(
    val items: List<ComicDto>,
    val page: Int,
    val totalPages: Int,
)

@Serializable
class ComicDto(
    val id: Int,
    val slug: String,
    private val title: String,
    private val alt: String? = null,
    private val type: String? = null,
    private val genres: List<String>? = null,
    private val status: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val synopsis: String? = null,
    private val coverUrl: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/manga/$slug/"
        title = this@ComicDto.title
        thumbnail_url = coverUrl
        author = this@ComicDto.author.removePlaceholder()
        artist = this@ComicDto.artist.removePlaceholder()
        genre = (genres.orEmpty() + listOfNotNull(type)).joinToString().ifEmpty { null }
        description = listOfNotNull(
            synopsis.removePlaceholder(),
            alt.removePlaceholder()?.let { "Nama alternatif: $it" },
        ).joinToString("\n\n")
        status = when (this@ComicDto.status?.lowercase()) {
            "ongoing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            "hiatus" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
    }

    private fun String?.removePlaceholder() = this?.trim()?.takeIf { it.isNotEmpty() && it != "-" && it != "Tidak diketahui" }
}

@Serializable
class ChapterDto(
    val id: Int,
    private val n: Double? = null,
    private val title: String? = null,
    private val releasedAt: Long? = null,
) {
    fun toSChapter(comicSlug: String) = SChapter.create().apply {
        val number = n?.toString()?.removeSuffix(".0") ?: id.toString()

        url = "/$comicSlug-chapter-${number.replace('.', '-')}/"
        name = title?.ifBlank { null } ?: "Chapter $number"
        chapter_number = n?.toFloat() ?: -1f
        date_upload = releasedAt ?: 0L
    }

    // The site does not open the chapter when the number and the id do not match
    fun getWebPath(comicSlug: String): String? {
        val number = n?.let { "%.3f".format(Locale.ROOT, it).trimEnd('0').trimEnd('.') } ?: return null

        return "/read/id/$comicSlug/ch$number-$id/"
    }
}

@Serializable
class ChapterPagesDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val url: String,
)
