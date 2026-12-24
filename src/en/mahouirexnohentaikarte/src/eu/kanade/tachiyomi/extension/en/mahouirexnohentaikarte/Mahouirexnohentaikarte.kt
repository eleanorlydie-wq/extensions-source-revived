package eu.kanade.tachiyomi.extension.en.mahouirexnohentaikarte

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale

class Mahouirexnohentaikarte : HttpSource() {

    override val name = "Mahouirexnohentaikarte"

    override val baseUrl = "https://mahouirexnohentaikarte.com"

    override val lang = "en"

    override val supportsLatest = false

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // ============================== Popular ===============================
    // The site has a single title, its home page is the title page
    override fun popularMangaRequest(page: Int) = GET(baseUrl, headers)

    override fun popularMangaParse(response: Response) = MangasPage(listOf(mangaDetailsParse(response)), false)

    // =============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int) = throw UnsupportedOperationException()

    override fun latestUpdatesParse(response: Response) = throw UnsupportedOperationException()

    // =============================== Search ===============================
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        val url = query.trim().toHttpUrlOrNull()
            ?: return fetchPopularManga(page).map { result ->
                MangasPage(result.mangas.filter { it.title.contains(query.trim(), ignoreCase = true) }, false)
            }

        if (url.host != baseUrl.toHttpUrl().host) throw Exception("Unsupported url")

        return fetchPopularManga(page)
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList) = throw UnsupportedOperationException()

    override fun searchMangaParse(response: Response) = throw UnsupportedOperationException()

    // =============================== Details ==============================
    override fun mangaDetailsRequest(manga: SManga) = GET(baseUrl, headers)

    override fun mangaDetailsParse(response: Response) = SManga.create().apply {
        val document = response.asJsoup()

        url = MANGA_URL
        title = document.selectFirst("h1")!!.text()
        thumbnail_url = document.selectFirst("picture img")?.let { cover ->
            // The largest size is the last one
            cover.attr("srcset").substringAfterLast(", ").substringBefore(" ").ifEmpty { cover.absUrl("src") }
        }
        author = document.selectFirst("dl div:has(> dt:containsOwn(Author)) > dd")?.text()
        genre = document.select("h1 ~ ul li").joinToString { it.text() }
        description = buildString {
            append(document.selectFirst(".synopsis")?.text().orEmpty())
            document.selectFirst("h1 + p")?.let { append("\n\nAlternative Names: ", it.text()) }
        }.trim()
        status = when (document.selectFirst("dl div:has(> dt:containsOwn(Status)) > dd")?.text()?.lowercase()) {
            "on going", "ongoing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
    }

    // ============================== Chapters ==============================
    override fun chapterListRequest(manga: SManga) = GET(baseUrl, headers)

    override fun chapterListParse(response: Response) = response.asJsoup().select("#chapters ol > li > a").map { element ->
        SChapter.create().apply {
            // Same format as before the site left its old engine, to keep the reading history
            url = element.absUrl("href") + "/?style=list"
            name = element.attr("title").ifEmpty { element.selectFirst("span.truncate")!!.text() }
            date_upload = dateFormat.tryParse(element.selectFirst("time")?.attr("datetime"))
        }
    }

    // =============================== Pages ================================
    override fun getChapterUrl(chapter: SChapter) = chapter.url.substringBefore("/?style=list")

    override fun pageListRequest(chapter: SChapter): Request = GET(getChapterUrl(chapter), headers)

    override fun pageListParse(response: Response) = response.asJsoup().select("img[src*=/storage/manga/chapter-]").mapIndexed { index, element ->
        Page(index, imageUrl = element.absUrl("src"))
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    companion object {
        private const val MANGA_URL = "/manga/mahoui-rex-no-hentai-karte/"
    }
}
