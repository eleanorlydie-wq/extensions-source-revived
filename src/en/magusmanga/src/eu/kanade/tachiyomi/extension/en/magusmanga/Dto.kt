package eu.kanade.tachiyomi.extension.en.magusmanga

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
class SeriesPageDto(
    val data: List<SeriesDto>,
    val next: Int? = null,
)

@Serializable
class SeriesDto(
    private val id: Int,
    private val slug: String,
    private val title: String,
    private val alternativeTitles: String? = null,
    private val description: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val cover: String? = null,
    private val type: String? = null,
    private val status: String? = null,
    private val genres: List<GenreDto> = emptyList(),
) {
    val isNovel get() = type == "NOVEL"

    fun toSManga() = SManga.create().apply {
        url = "$slug#$id"
        title = this@SeriesDto.title
        thumbnail_url = cover
        author = this@SeriesDto.author?.takeUnless { it.isEmpty() }
        artist = this@SeriesDto.artist?.takeUnless { it.isEmpty() }
        description = buildString {
            this@SeriesDto.description?.takeUnless { it.isEmpty() }?.let {
                val body = Jsoup.parseBodyFragment(it.replace("\n", "<br>")).body()
                body.select("p").append("<br><br>")
                append(body.wholeText().trim().replace(BLANK_LINES_REGEX, "\n\n"))
            }
            alternativeTitles?.takeUnless { it.isBlank() }?.let {
                append("\n\nAlternative Names: ", it.trim())
            }
        }.trim()
        genre = buildList {
            type?.let { add(it.lowercase().replaceFirstChar(Char::uppercase)) }
            genres.forEach { add(it.name) }
        }.distinct().joinToString()
        status = when (this@SeriesDto.status) {
            "ONGOING", "MASS_RELEASED", "COMING_SOON" -> SManga.ONGOING
            "COMPLETED" -> SManga.COMPLETED
            "HIATUS" -> SManga.ON_HIATUS
            "CANCELLED", "DROPPED" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class GenreDto(
    val name: String,
    val slug: String,
)

@Serializable
class ChapterPageDto(
    val data: List<ChapterDto>,
    val nextCursor: String? = null,
)

@Serializable
class ChapterDto(
    private val id: Int,
    private val slug: String,
    private val number: Float,
    private val title: String? = null,
    private val createdAt: String? = null,
    val requiresPurchase: Boolean = false,
) {
    fun toSChapter(seriesSlug: String) = SChapter.create().apply {
        val prefix = if (requiresPurchase) "🔒 " else ""
        val suffix = if (title.isNullOrBlank()) "" else " - $title"
        url = "/series/$seriesSlug/$slug#$id"
        name = "${prefix}Chapter ${number.toString().removeSuffix(".0")}$suffix"
        chapter_number = number
        date_upload = dateFormat.tryParse(createdAt)
    }
}

@Serializable
class PageListDto(
    val images: List<ImageDto> = emptyList(),
    val requiresPurchase: Boolean = false,
)

@Serializable
class ImageDto(
    val url: String,
    val order: Int = 0,
)

private val BLANK_LINES_REGEX = Regex("""\s*\n\s*\n\s*""")

private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}
