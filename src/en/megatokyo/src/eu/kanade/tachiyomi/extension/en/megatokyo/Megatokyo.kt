package eu.kanade.tachiyomi.extension.en.megatokyo

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.tryParse
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale

class Megatokyo : HttpSource() {

    override val name = "Megatokyo"

    override val baseUrl = "https://megatokyo.com"

    override val lang = "en"

    override val supportsLatest = false

    private val dateParser = SimpleDateFormat("MMMMM dd, yyyy", Locale.US)

    override fun fetchPopularManga(page: Int): Observable<MangasPage> {
        val manga = SManga.create().apply {
            setUrlWithoutDomain("/archive.php?list_by=date")
            title = "Megatokyo"
            artist = "Fred Gallagher"
            author = "Fred Gallagher"
            status = SManga.ONGOING
            description = "Relax, we understand j00"
            thumbnail_url = "https://i.ibb.co/yWQM1gY/megatokyo.png"
        }

        return Observable.just(MangasPage(listOf(manga), false))
    }

    override fun fetchMangaDetails(manga: SManga): Observable<SManga> = fetchPopularManga(1)
        .map { it.mangas.first().apply { initialized = true } }

    // The site has no archive page anymore, the stored manga url only identifies the entry
    override fun getMangaUrl(manga: SManga): String = baseUrl

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> = fetchPopularManga(page).map { mangasPage ->
        MangasPage(mangasPage.mangas.filter { it.title.contains(query.trim(), ignoreCase = true) }, false)
    }

    override fun chapterListRequest(manga: SManga): Request = GET(baseUrl, headers)

    // The home page shows the newest strip, strips are numbered from 1 without gaps.
    // Only the newest one comes with a title and a date.
    override fun chapterListParse(response: Response): List<SChapter> {
        val latestInfo = response.asJsoup().selectFirst("#strip img")?.attr("title").orEmpty()
        val latestNumber = numberRegex.find(latestInfo)?.groupValues?.get(1)?.toInt()
            ?: throw Exception("Could not find the latest strip")

        return (latestNumber downTo 1).map { number ->
            SChapter.create().apply {
                url = "./strip/$number"
                chapter_number = number.toFloat()
                name = number.toString().padStart(4, '0')
                if (number == latestNumber) {
                    titleRegex.find(latestInfo)?.let { name += " - ${it.groupValues[1]}" }
                    date_upload = dateParser.tryParse(
                        latestInfo.substringAfterLast("Number ").substringAfter(", ").replace(ordinalRegex, "$1"),
                    )
                }
            }
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/strip/${chapter.url.substringAfterLast("/")}"

    override fun pageListRequest(chapter: SChapter): Request = GET(getChapterUrl(chapter), headers)

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        return document.select("#strip img").mapIndexed { i, element ->
            Page(i, imageUrl = element.absUrl("src"))
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    override fun popularMangaRequest(page: Int): Request = throw UnsupportedOperationException()
    override fun popularMangaParse(response: Response): MangasPage = throw UnsupportedOperationException()

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = throw UnsupportedOperationException()
    override fun searchMangaParse(response: Response): MangasPage = throw UnsupportedOperationException()

    override fun latestUpdatesRequest(page: Int): Request = throw UnsupportedOperationException()
    override fun latestUpdatesParse(response: Response): MangasPage = throw UnsupportedOperationException()

    override fun mangaDetailsParse(response: Response): SManga = throw UnsupportedOperationException()

    companion object {
        private val numberRegex = "Comic (\\d+)".toRegex()
        private val titleRegex = "\"(.+)\"".toRegex()
        private val ordinalRegex = "(\\d+)(st|nd|rd|th)".toRegex()
    }
}
