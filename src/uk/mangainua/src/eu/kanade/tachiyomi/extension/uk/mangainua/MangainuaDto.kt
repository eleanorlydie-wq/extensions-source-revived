package eu.kanade.tachiyomi.extension.uk.mangainua

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable
class SearchDto(
    val page: Int,
    val pages: Int,
    val items: List<MangaDto>,
)

@Serializable
class MangaDto(
    private val name: String,
    private val img: String? = null,
    private val url: String,
) {
    // If there is no img, it's (probably) deleted manga, but site still shows it in search results
    fun toSManga(baseUrl: String): SManga? = if (img.isNullOrEmpty()) {
        null
    } else {
        SManga.create().apply {
            // The site answers with relative links in some lists and with full links in others
            url = baseUrl.toHttpUrl().resolve(this@MangaDto.url)!!.encodedPath
            title = name
            thumbnail_url = baseUrl.toHttpUrl().resolve(img)?.toString()
        }
    }
}

@Serializable
class ChaptersDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    private val tom: String,
    private val num: String,
    private val name: String,
    private val link: String,
    private val date: Long,
    private val team: String,
) {
    fun toSChapter(baseUrl: String) = SChapter.create().apply {
        url = baseUrl.toHttpUrl().resolve(link)!!.encodedPath
        name = buildString {
            append("Том $tom. Розділ $num")
            if (this@ChapterDto.name.isNotEmpty()) append(" - ${this@ChapterDto.name}")
        }
        scanlator = team.ifEmpty { null }
        date_upload = date * 1000L
        chapter_number = num.toFloatOrNull() ?: 0f
    }
}
