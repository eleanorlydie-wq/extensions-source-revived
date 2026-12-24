package eu.kanade.tachiyomi.extension.fr.lesporoiniens

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal const val CHAPTER_ID_PREFIX = "id/"

@Serializable
class WorksDto(
    val items: List<WorkDto>,
    private val total: Int = 0,
    private val page: Int = 1,
    private val limit: Int = 24,
) {
    val hasNextPage get() = page * limit < total
}

@Serializable
class WorkDto(
    val slug: String,
    val title: String,
    private val coverUrl: String? = null,
    private val status: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val description: String? = null,
    private val altTitles: List<String>? = null,
    private val tags: List<String>? = null,
) {
    fun toSManga() = SManga.create().apply {
        title = this@WorkDto.title
        url = "/${toSlug(title)}"
        thumbnail_url = coverUrl
        author = this@WorkDto.author
        artist = this@WorkDto.artist
        genre = tags?.joinToString()
        status = when (this@WorkDto.status) {
            "en_cours" -> SManga.ONGOING
            "en_pause" -> SManga.ON_HIATUS
            "termine" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
        description = buildString {
            append(this@WorkDto.description.orEmpty())
            if (!altTitles.isNullOrEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative Titles:\n")
                append(altTitles.joinToString("\n") { "• $it" })
            }
        }
    }
}

@Serializable
class ChapterGroupsDto(
    val groups: List<ChapterGroupDto>,
)

@Serializable
class ChapterGroupDto(
    val volume: String? = null,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val id: String,
    private val number: String? = null,
    private val label: String? = null,
    private val title: String? = null,
    private val publishedAt: String? = null,
    val locked: Boolean = false,
) {
    fun toSChapter(mangaSlug: String, volume: String?, isOneShot: Boolean) = SChapter.create().apply {
        url = "/$mangaSlug/${number ?: "$CHAPTER_ID_PREFIX$id"}"
        name = buildString {
            if (isOneShot) {
                append("One Shot")
            } else {
                if (!volume.isNullOrBlank()) append("Vol. $volume ")
                append(number?.let { "Ch. $it" } ?: label ?: "Hors-série")
            }
            if (!this@ChapterDto.title.isNullOrBlank()) append(" – ${this@ChapterDto.title}")
        }
        chapter_number = number?.toFloatOrNull() ?: -1f
        date_upload = dateFormat.tryParse(publishedAt)
    }
}

@Serializable
class PagesDto(
    val pages: List<String>,
)

private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}

private val accentsMap = mapOf(
    'à' to 'a', 'á' to 'a', 'â' to 'a', 'ä' to 'a', 'ã' to 'a',
    'è' to 'e', 'é' to 'e', 'ê' to 'e', 'ë' to 'e',
    'ì' to 'i', 'í' to 'i', 'î' to 'i', 'ï' to 'i',
    'ò' to 'o', 'ó' to 'o', 'ô' to 'o', 'ö' to 'o', 'õ' to 'o',
    'ù' to 'u', 'ú' to 'u', 'û' to 'u', 'ü' to 'u',
    'ç' to 'c', 'ñ' to 'n',
)

private val nonSlugChars = Regex("[^a-z0-9\\s-]")
private val whitespace = Regex("\\s")

fun toSlug(title: String): String = title
    .lowercase()
    .map { accentsMap[it] ?: it }
    .joinToString("")
    .replace(nonSlugChars, "")
    .replace(whitespace, "-")
