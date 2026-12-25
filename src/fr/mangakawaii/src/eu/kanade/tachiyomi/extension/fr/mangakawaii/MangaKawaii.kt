package eu.kanade.tachiyomi.extension.fr.mangakawaii

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.util.Calendar

class MangaKawaii : HttpSource() {

    override val name = "Mangakawaii"
    override val baseUrl = "https://www.mangakawaii.fr"
    override val lang = "fr"
    override val supportsLatest = true

    // Popular
    override fun popularMangaRequest(page: Int) = listRequest(page) {
        addQueryParameter("sort", "views")
    }

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("a.mk-card[href*=/manga/]").map { element ->
            SManga.create().apply {
                title = element.selectFirst("p.mk-display")!!.text()
                setUrlWithoutDomain(element.absUrl("href"))
                thumbnail_url = element.selectFirst("img")?.absUrl("src")
            }
        }
        val hasNextPage = document.selectFirst("nav[aria-label=Pagination] a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun listRequest(page: Int, parameters: HttpUrl.Builder.() -> Unit): Request {
        val url = "$baseUrl/mangas".toHttpUrl().newBuilder()
            .apply(parameters)
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url, headers)
    }

    // Latest
    override fun latestUpdatesRequest(page: Int) = listRequest(page) {
        addQueryParameter("sort", "last_updated")
        addQueryParameter("dir", "desc")
    }

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // Search
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = listRequest(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
    }

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    // Manga details
    override fun mangaDetailsParse(response: Response): SManga = SManga.create().apply {
        val document = response.asJsoup()
        val info = document.select("details p")
        thumbnail_url = document.selectFirst("img.shadow-2xl")?.absUrl("src")
        description = document.selectFirst("[x-ref=desc]")?.text()
        author = document.select("i.fa-pen-nib ~ a:not(i.fa-paintbrush ~ a)").eachText().distinct().joinToString()
        artist = document.select("i.fa-paintbrush ~ a").eachText().distinct().joinToString()
        genre = document.select("a.mk-pill[href*=genres]").joinToString { it.text() }
        status = when (info.firstOrNull()?.text()?.substringAfterLast("·")?.trim()) {
            "En Cours" -> SManga.ONGOING
            "Terminé" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }

        // add alternative name to manga description
        val altNames = info.getOrNull(1)?.text().orEmpty()
        if (altNames.isNotEmpty()) {
            description = buildString {
                if (!description.isNullOrBlank()) {
                    append(description)
                    append("\n\n")
                }
                append("Alternative Names: ")
                append(altNames)
            }
        }
    }

    // Chapter list
    override fun chapterListParse(response: Response): List<SChapter> {
        var document = response.asJsoup()
        val nextPagesUrl = document.selectFirst("#chapitres")?.absUrl("data-url")
        val rows = document.select("div.ch-row")

        // The page holds the newest chapters, the site loads the others while scrolling
        val pageHeaders = headersBuilder()
            .set("Referer", document.location())
            .set("X-Requested-With", "fetch")
            .build()
        var page = 1
        while (!document.selectFirst("[data-ch-next]")?.attr("data-ch-next").isNullOrEmpty()) {
            page++
            val nextResponse = client.newCall(GET("$nextPagesUrl?page=$page&ch=&order=desc", pageHeaders)).execute()
            if (!nextResponse.isSuccessful) {
                nextResponse.close()
                throw Exception("Le site refuse la suite de la liste des chapitres (HTTP ${nextResponse.code}) : ouvrez-la dans WebView")
            }
            document = nextResponse.asJsoup()
            rows += document.select("div.ch-row")
        }

        return rows.map {
            SChapter.create().apply {
                val link = it.selectFirst("a.ch-num")!!
                // Saved chapters have the language in their address, the site dropped it from its links
                setUrlWithoutDomain(link.absUrl("href").replace(CHAPTER_URL_REGEX, "$1/fr/$2"))
                name = link.text()
                date_upload = parseDate(it.selectFirst("p:not(.ch-title)")?.text().orEmpty())
            }
        }
    }

    override fun getChapterUrl(chapter: SChapter) = baseUrl + chapter.url.replace(LANGUAGE_REGEX, "/")

    private fun parseDate(date: String): Long {
        if (date == "hier") return Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
        val (number, unit) = DATE_REGEX.find(date)?.destructured ?: return 0L
        val field = when {
            unit.startsWith("s") && !unit.startsWith("sem") -> Calendar.SECOND
            unit.startsWith("mi") -> Calendar.MINUTE
            unit.startsWith("h") -> Calendar.HOUR
            unit.startsWith("j") -> Calendar.DAY_OF_MONTH
            unit.startsWith("sem") -> Calendar.WEEK_OF_YEAR
            unit.startsWith("mo") -> Calendar.MONTH
            unit.startsWith("an") -> Calendar.YEAR
            else -> return 0L
        }
        return Calendar.getInstance().apply { add(field, -number.toInt()) }.timeInMillis
    }

    // Pages: the site opens its chapters only in its own reader
    override fun fetchPageList(chapter: SChapter): Observable<List<Page>> = Observable.error(Exception("Le site n'ouvre ses chapitres que dans son propre lecteur : ouvrez-les dans WebView"))

    override fun pageListParse(response: Response): List<Page> = throw UnsupportedOperationException()

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    companion object {
        private val CHAPTER_URL_REGEX = Regex("""(/manga/[^/]+)/([^/]+)$""")
        private val LANGUAGE_REGEX = Regex("""/fr/(?=[^/]+$)""")
        private val DATE_REGEX = Regex("""(\d+) ?(\p{L}+)""")
    }
}
