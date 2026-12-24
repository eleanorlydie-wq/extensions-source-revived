package eu.kanade.tachiyomi.multisrc.vinetheme

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
class SeriesListDto(
    val data: List<SeriesDto> = emptyList(),
    val meta: MetaDto? = null,
)

@Serializable
class MetaDto(
    val hasMore: Boolean = false,
)

@Serializable
class DetailsDto(
    val series: SeriesDto,
    val chapters: List<ChapterDto> = emptyList(),
    val totalPages: Int = 1,
)

@Serializable
class SeriesDto(
    private val id: String,
    val slug: String,
    private val title: String,
    private val coverImage: String? = null,
    private val description: String? = null,
    private val status: String? = null,
    private val type: String? = null,
    private val originalTitle: String? = null,
    private val aliases: List<String> = emptyList(),
    private val genres: List<GenreDto> = emptyList(),
    private val tags: List<GenreDto> = emptyList(),
    val team: TeamDto? = null,
) {
    // Hard-coded and not configurable
    fun isBlocked() = (genres + tags).any { it.isBlocked() } ||
        (aliases + listOfNotNull(slug, title, originalTitle, description)).any(BLOCKED_CONTENT::containsMatchIn)

    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = "$slug#${id.withoutPrefix()}"
        title = this@SeriesDto.title
        thumbnail_url = coverImage?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
    }

    fun toDetailedSManga(baseUrl: String, bookAuthor: String?) = toSManga(baseUrl).apply {
        author = bookAuthor
        description = buildString {
            this@SeriesDto.description?.let { html ->
                val body = Jsoup.parseBodyFragment(html).body()
                body.select("p").forEach { it.appendText("\n\n") }
                append(body.wholeText().trim())
            }
            val altTitles = (listOfNotNull(originalTitle) + aliases)
                .map { it.trim() }
                .filterNot { it.isEmpty() || it.equals(this@SeriesDto.title, ignoreCase = true) }
                .distinct()
            if (altTitles.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative names:")
                altTitles.forEach { append("\n- ", it) }
            }
        }
        genre = (listOfNotNull(type?.lowercase()?.replaceFirstChar(Char::uppercase)) + (genres + tags).map { it.name.trim() })
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString()
        status = when (this@SeriesDto.status) {
            "ONGOING", "UPCOMING" -> SManga.ONGOING
            "COMPLETED" -> SManga.COMPLETED
            "HIATUS" -> SManga.ON_HIATUS
            "DROPPED", "CANCELLED", "DISCONTINUED" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class TeamDto(
    val name: String? = null,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val number: Double,
    private val title: String? = null,
    private val publishedAt: String? = null,
    val isLocked: Boolean = false,
) {
    fun toSChapter(series: SeriesDto) = SChapter.create().apply {
        val numberString = number.toString().removeSuffix(".0")
        url = "/series/${series.slug}/chapter-$numberString#${id.withoutPrefix()}"
        val chapterTitle = title.orEmpty().trim()
        val chapterName = when {
            chapterTitle.isEmpty() || chapterTitle == numberString -> "Chapter $numberString"
            chapterTitle.startsWith("Chapter", ignoreCase = true) -> chapterTitle
            else -> "Chapter $numberString: $chapterTitle"
        }
        name = if (isLocked) "🔒 $chapterName" else chapterName
        chapter_number = number.toFloat()
        date_upload = dateFormat.tryParse(publishedAt)
        scanlator = series.team?.name
    }
}

@Serializable
class ReaderDto(
    val chapter: ReaderChapterDto,
)

@Serializable
class ReaderChapterDto(
    val pages: List<PageDto> = emptyList(),
)

@Serializable
class PageDto(
    val imageUrl: String? = null,
)

@Serializable
class GenreListDto(
    val genres: List<GenreDto> = emptyList(),
    val tags: List<GenreDto> = emptyList(),
)

@Serializable
class GenreDto(
    val name: String = "",
    val slug: String = "",
    val count: Int? = null,
) {
    fun isBlocked() = BLOCKED_CONTENT.containsMatchIn(name)
}

@Serializable
class JsonLdDto(
    @SerialName("__html") val html: String,
)

@Serializable
class BookDto(
    val author: PersonDto? = null,
)

@Serializable
class PersonDto(
    val name: String? = null,
)

private val BLOCKED_CONTENT = Regex("""\b(loli|lolis|lolicon|lolita|shota|shotas|shotacon|toddlercon|underage|shoujo kyouiku)\b""", RegexOption.IGNORE_CASE)

// Ids carried over from a site's previous platform are prefixed, e.g. "kayn-s-304" and "kayn-c-16824".
// Entries saved back then hold the bare number.
private fun String.withoutPrefix() = substringAfterLast('-')

private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}
