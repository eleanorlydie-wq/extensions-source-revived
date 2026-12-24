package eu.kanade.tachiyomi.extension.en.elftoon

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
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
    val totalPages: Int? = null,
) {
    companion object {
        // A comic page can also carry the payload of the novel it is based on
        fun matches(element: JsonElement): Boolean {
            if (element !is JsonObject || "chapters" !in element) return false
            val series = element["series"] as? JsonObject ?: return false
            val type = (series["type"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            return !type.contains("NOVEL", ignoreCase = true)
        }
    }
}

@Serializable
class SeriesDto(
    private val title: String,
    private val slug: String,
    private val urlSlug: String? = null,
    private val coverImage: String? = null,
    private val description: String? = null,
    private val altTitle: String? = null,
    private val originalTitle: String? = null,
    private val aliases: List<String>? = null,
    private val status: String? = null,
    private val type: String? = null,
    private val genres: List<NameDto>? = null,
    private val tags: List<NameDto>? = null,
) {
    val pathSlug: String
        get() = urlSlug?.ifBlank { null } ?: slug

    fun toSManga(baseUrl: String) = SManga.create().apply {
        val seriesTitle = this@SeriesDto.title

        url = "/manga/$pathSlug/"
        title = seriesTitle
        thumbnail_url = coverImage?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
        description = buildString {
            append(this@SeriesDto.description.orEmpty().trim())

            val altNames = (listOfNotNull(altTitle, originalTitle) + aliases.orEmpty())
                .map(String::trim)
                .filter { it.isNotEmpty() && !it.equals(seriesTitle, ignoreCase = true) }
                .distinct()
            if (altNames.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative Titles: ", altNames.joinToString())
            }
        }
        genre = buildList {
            type?.lowercase()?.replaceFirstChar(Char::uppercase)?.let(::add)
            (genres.orEmpty() + tags.orEmpty()).mapNotNullTo(this) { it.name }
        }.distinct().joinToString()
        status = when (this@SeriesDto.status) {
            "ONGOING", "UPCOMING" -> SManga.ONGOING
            "COMPLETED" -> SManga.COMPLETED
            "HIATUS" -> SManga.ON_HIATUS
            "DROPPED", "DISCONTINUED", "CANCELLED" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class NameDto(
    val name: String? = null,
)

@Serializable
class ChapterDto(
    private val number: Double,
    private val title: String? = null,
    private val publishedAt: String? = null,
    val isLocked: Boolean? = null,
) {
    fun toSChapter(seriesSlug: String) = SChapter.create().apply {
        val numberString = number.toBigDecimal().stripTrailingZeros().toPlainString()
        val chapterTitle = title?.trim()?.takeIf { it.isNotEmpty() && it != numberString }

        url = "/$seriesSlug-chapter-${numberString.replace('.', '-')}/"
        name = when {
            chapterTitle == null -> "Chapter $numberString"
            chapterTitle.startsWith("Chapter", ignoreCase = true) -> chapterTitle
            else -> "Chapter $numberString: $chapterTitle"
        }
        chapter_number = number.toFloat()
        date_upload = dateFormat.tryParse(publishedAt)
    }
}

@Serializable
class ChapterPagesDto(
    val chapter: ChapterImagesDto,
) {
    companion object {
        fun matches(element: JsonElement): Boolean = element is JsonObject &&
            (element["chapter"] as? JsonObject)?.containsKey("pages") == true
    }
}

@Serializable
class ChapterImagesDto(
    val pages: List<PageDto>? = null,
)

@Serializable
class PageDto(
    val imageUrl: String? = null,
    private val fragmentMap: String? = null,
) {
    val isProtected: Boolean
        get() = fragmentMap != null || imageUrl.isNullOrBlank()
}

private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}
