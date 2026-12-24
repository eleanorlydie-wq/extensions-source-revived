package eu.kanade.tachiyomi.extension.fr.lanortrad

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale

class LanorTrad : HttpSource() {

    override val name = "LanorTrad"
    override val baseUrl = "https://lanortrad.com"
    override val lang = "fr"
    override val supportsLatest = false

    // The image host refuses requests without it
    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    override fun popularMangaRequest(page: Int): Request = GET(SERIES_PATH.toUrl(), headers)

    override fun popularMangaParse(response: Response): MangasPage = MangasPage(response.parseSeries().map { it.toSManga() }, false)

    override fun latestUpdatesRequest(page: Int): Request = throw UnsupportedOperationException()

    override fun latestUpdatesParse(response: Response): MangasPage = throw UnsupportedOperationException()

    // Source stores all manga metadata in a single JS file
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = GET(SERIES_PATH.toUrl(query), headers)

    override fun searchMangaParse(response: Response): MangasPage {
        val query = response.request.url.fragment.orEmpty()
        val mangas = response.parseSeries()
            .filter { it.title.contains(query, ignoreCase = true) }
            .map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    override fun mangaDetailsRequest(manga: SManga): Request = GET(SERIES_PATH.toUrl(manga.url), headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val id = response.request.url.fragment
        return response.parseSeries().find { it.id == id }?.toSManga() ?: throw Exception("Manga not found")
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url.toSlug()}/"

    override fun chapterListRequest(manga: SManga): Request = GET(CHAPTERS_PATH.toUrl(manga.url), headers)

    override fun chapterListParse(response: Response): List<SChapter> {
        val seriesId = response.request.url.fragment!!
        val series = response.body.string().parseChapterIndex()[seriesId] ?: throw Exception("Manga not found")

        return series.entries.map { entry ->
            SChapter.create().apply {
                name = if (entry.isOneshot) "Oneshot" else "Chapitre ${entry.number}"
                // Reader page of the old site, kept so that saved chapters still match
                url = baseUrl.toHttpUrl().newBuilder()
                    .addPathSegment("Manga")
                    .addPathSegment(seriesId)
                    .addPathSegment("$name.html")
                    .build()
                    .encodedPath
                chapter_number = entry.number.toFloatOrNull() ?: -1f
                date_upload = dateFormat.tryParse(entry.date)
            }
        }.sortedByDescending { it.chapter_number }
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (seriesId, number) = chapter.idAndNumber()
        val page = if (number.toFloatOrNull() == null) "lecture" else "chapitre-$number"
        return "$baseUrl/manga/${seriesId.toSlug()}/$page/"
    }

    override fun pageListRequest(chapter: SChapter): Request {
        val (seriesId, number) = chapter.idAndNumber()
        return GET(CHAPTERS_PATH.toUrl("$seriesId|$number"), headers)
    }

    override fun pageListParse(response: Response): List<Page> {
        val (seriesId, number) = response.request.url.fragment!!.split("|")
        val body = response.body.string()

        val series = body.parseChapterIndex()[seriesId] ?: throw Exception("Manga not found")
        val chapter = series.entries.find { it.number == number }
            ?: series.entries.singleOrNull { it.isOneshot }
            ?: throw Exception("Chapter not found")

        val pagesPath = body.substringAfter("window.CHAPTER_PAGES =").substringBeforeLast(";")
            .parseAs<Map<String, String>>()
            .getValue(seriesId)
        val files = client.newCall(GET("$baseUrl/$pagesPath", headers)).execute()
            .parseAs<Map<String, PageFilesDto>> { it.substringAfterLast("] =").substringBeforeLast(";") }
            .getValue(chapter.number)
            .files

        val folderUrl = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("Manga")
            .addPathSegment(seriesId)
            .addPathSegments(chapter.folder)
            .build()

        return files.mapIndexed { i, file ->
            Page(i, imageUrl = folderUrl.newBuilder().addPathSegment(file).build().toString())
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    private fun String.toUrl(fragment: String? = null) = "$baseUrl/$this".toHttpUrl().newBuilder().fragment(fragment).build()

    private fun String.toSlug() = lowercase().replace(nonSlugRegex, "-").trim('-')

    // "/Manga/Tougen%20Anki/Chapitre%2012.html" -> "Tougen Anki", "12"
    private fun SChapter.idAndNumber(): Pair<String, String> {
        val segments = "$baseUrl$url".toHttpUrl().pathSegments
        return segments[1] to segments.last().removeSuffix(".html").substringAfterLast(" ")
    }

    private fun String.parseChapterIndex(): Map<String, SeriesChaptersDto> = substringAfter("return expand(").substringBefore(");").parseAs()

    private fun Response.parseSeries(): List<LanorMangaDto> = parseAs { js ->
        js.replace(commentRegex, "")
            .substringAfter("window.SERIES =")
            .substringBeforeLast(";")
            // Wrap unquoted javascript object keys in double quotes, leaving strings alone
            .replace(stringOrKeyRegex) { match ->
                val key = match.groupValues[1]
                if (key.isEmpty()) match.value else "\"$key\":"
            }
    }

    private fun LanorMangaDto.toSManga() = SManga.create().also { manga ->
        manga.title = title
        manga.thumbnail_url = if (cover.startsWith("http")) {
            cover
        } else {
            baseUrl.toHttpUrl().newBuilder()
                .addPathSegments(cover.removePrefix("/"))
                .build()
                .toString()
        }
        manga.url = id
        manga.description = description
        manga.status = when (status.lowercase()) {
            "en cours" -> SManga.ONGOING
            "terminé" -> SManga.COMPLETED
            "en pause" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
        manga.genre = genres.joinToString { it.trim() }
        manga.author = author
        manga.artist = artist
    }

    companion object {
        private const val SERIES_PATH = "js/data/series.js"
        private const val CHAPTERS_PATH = "js/data/chapters.js"

        private val commentRegex = Regex("""^\s*//.*$""", RegexOption.MULTILINE)
        private val stringOrKeyRegex = Regex(""""[^"\\]*(?:\\.[^"\\]*)*"|([a-zA-Z0-9_]+)\s*:""")
        private val nonSlugRegex = Regex("[^a-z0-9]+")
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    }
}
