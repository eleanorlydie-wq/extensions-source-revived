package eu.kanade.tachiyomi.extension.en.yaoihub

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val name: String,
    private val alternateName: List<String> = emptyList(),
    private val description: String? = null,
    private val image: String? = null,
    val genre: List<String> = emptyList(),
    private val author: List<PersonDto> = emptyList(),
    private val illustrator: List<PersonDto> = emptyList(),
) {
    fun toSManga() = SManga.create().apply {
        title = name
        thumbnail_url = image
        author = this@SeriesDto.author.joinToString { it.name }
        artist = illustrator.joinToString { it.name }
        description = buildString {
            append(this@SeriesDto.description.orEmpty())
            if (alternateName.isNotEmpty()) {
                append("\n\nAlternative Names:\n", alternateName.joinToString("\n"))
            }
        }.trim()
    }
}

@Serializable
class PersonDto(
    val name: String,
)

@Serializable
class ChapterListDto(
    private val mangaSlug: String,
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val number: Double,
    private val slug: String,
    private val title: String? = null,
    private val publishedAt: String? = null,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        // Same format as before the site moved, to keep the reading history
        url = "https://yaoihub.org/manga/$mangaSlug/$slug/?style=list"
        name = buildString {
            append("Chapter ", number.toString().removeSuffix(".0"))
            if (!title.isNullOrBlank()) append(" - ", title)
        }
        chapter_number = number.toFloat()
        date_upload = publishedAt?.let(Instant::parseOrNull)?.toEpochMilliseconds() ?: 0L
    }
}

@Serializable
class ReaderDto(
    private val slug: String,
    val images: List<ImageDto>,
)

@Serializable
class ImageDto(
    val position: Int,
    val url: String,
)
