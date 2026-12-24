package eu.kanade.tachiyomi.extension.zh.creativecomic

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
class CatalogPageDto(
    val page: Int,
    val totalPages: Int,
    val items: List<CatalogItemDto>,
)

@Serializable
class CatalogItemDto(
    private val id: String,
    private val title: String,
    private val image: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = id
        title = this@CatalogItemDto.title.trim()
        thumbnail_url = image
    }
}

@Serializable
class ComicListDto(val items: List<ComicDto>)

@Serializable
class ComicDto(
    private val id: String,
    private val title: String,
    private val summary: String? = null,
    private val cover: CoverDto? = null,
    private val categories: List<NameDto> = emptyList(),
    private val tags: List<NameDto> = emptyList(),
    private val creators: List<NameDto> = emptyList(),
    private val status: String? = null,
    val updatedAt: String = "",
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun matches(words: List<String>): Boolean {
        val names = creators.map { it.name } + title
        return words.all { word -> names.any { it.contains(word, ignoreCase = true) } }
    }

    fun toSManga() = SManga.create().apply {
        url = id
        title = this@ComicDto.title.trim()
        thumbnail_url = cover?.url
        author = creators.joinToString { it.name }
        description = summary?.replace("\r\n", "\n")?.trim()
        genre = (categories + tags).map { it.name }.distinct().joinToString()
        status = when (this@ComicDto.status) {
            "serializing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class CoverDto(val url: String? = null)

@Serializable
class NameDto(val name: String)

@Serializable
class ChapterDto(
    val id: String,
    private val title: String? = null,
    private val volumeName: String? = null,
    private val number: Int,
    private val publishedAt: String? = null,
    private val access: AccessDto? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        url = id
        // Prepend lock emoji to name if locked
        val isLocked = access != null && access.kind != "free"
        val volume = volumeName?.trim().orEmpty().ifEmpty { "第 $number 話" }
        name = (if (isLocked) LOCK else "") + "$volume ${title.orEmpty()}".trim()
        date_upload = dateFormat.tryParse(publishedAt)
    }
}

@Serializable
class AccessDto(val kind: String)

@Serializable
class SessionDto(
    val pages: List<PageDto>,
    val ticket: String,
    val batch: BatchDto,
)

@Serializable
class PageDto(val id: Int, val sequence: Int)

@Serializable
class BatchDto(val images: List<ImageDto>, val validForMs: Long)

@Serializable
class ImageDto(val id: Int, val url: String)

@Serializable
class BatchRequestDto(val ticket: String, val start: Int)

@Serializable
class ErrorDto(val message: String)

const val LOCK = "\uD83D\uDD12"

private val dateFormat by lazy {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
}
