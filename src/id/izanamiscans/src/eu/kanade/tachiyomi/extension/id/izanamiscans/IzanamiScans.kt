package eu.kanade.tachiyomi.extension.id.izanamiscans

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import rx.Observable

// The site was renamed to Asmori. The old name is kept because the source id depends on it.
class IzanamiScans : HttpSource() {

    override val name = "Izanami Scans"

    override val baseUrl = "https://asmori.my.id"

    override val lang = "id"

    override val supportsLatest = true

    override val client: OkHttpClient = super.client.newBuilder()
        .rateLimit(3)
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // Popular
    override fun popularMangaRequest(page: Int) = searchMangaRequest(page, "", FilterList(SortFilter("popular")))

    override fun popularMangaParse(response: Response) = searchMangaParse(response)

    // Latest
    override fun latestUpdatesRequest(page: Int) = searchMangaRequest(page, "", FilterList(SortFilter("latest_update")))

    override fun latestUpdatesParse(response: Response) = searchMangaParse(response)

    // Search
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        val url = query.trim().takeIf { it.startsWith("https://") }?.toHttpUrlOrNull()
            ?: return super.fetchSearchManga(page, query, filters)

        // Addresses from before the rename, /manga/<slug>/, still lead to the same series
        val path = url.encodedPathSegments
        val slug = path.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || path[0] !in SERIES_PATHS || slug.isNullOrEmpty()) {
            throw Exception("Unsupported url")
        }

        val manga = SManga.create().apply { this.url = "/manga/$slug/" }
        return fetchMangaDetails(manga).map {
            it.url = manga.url
            MangasPage(listOf(it), false)
        }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/komik/".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("browse_search", query.trim())
            filters.filterIsInstance<UriFilter>().forEach { it.addToUri(this) }
            if (page > 1) addQueryParameter("browse_page", page.toString())
        }.build()

        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("article.series-card").map(::mangaFromElement)
        val hasNextPage = document.selectFirst("a.next.page-numbers") != null

        return MangasPage(mangas, hasNextPage)
    }

    private fun mangaFromElement(element: Element) = SManga.create().apply {
        // Stored in the form used before the rename, so that library entries stay the same
        url = "/manga/${element.selectFirst("a")!!.lastPathSegment()}/"
        title = element.selectFirst(".card-title")!!.text()
        thumbnail_url = element.selectFirst(".cover-wrap img")?.absUrl("src")
    }

    override fun getFilterList() = FilterList(
        SortFilter(),
        StatusFilter(),
        FormatFilter(),
        TypeFilter(),
        GenreFilter(),
    )

    // Details
    override fun getMangaUrl(manga: SManga) = baseUrl + manga.url.replaceFirst("/manga/", "/komik/")

    override fun mangaDetailsRequest(manga: SManga) = GET(getMangaUrl(manga), headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()

        return SManga.create().apply {
            title = document.selectFirst("h1.series-detail-title")!!.text()
            author = document.selectFirst(".series-author-fact strong")?.text()
            thumbnail_url = document.selectFirst(".series-detail-poster img")?.absUrl("src")
            status = when (document.selectFirst(".series-status-badge")?.text()?.lowercase()) {
                "ongoing" -> SManga.ONGOING
                "completed" -> SManga.COMPLETED
                "hiatus" -> SManga.ON_HIATUS
                "cancelled" -> SManga.CANCELLED
                else -> SManga.UNKNOWN
            }
            // The page holds the type and the genres twice
            genre = document.select(".series-type-badge, .series-genre-list a").eachText().distinct().joinToString()
            description = buildString {
                append(document.selectFirst("#seriesSynopsis")?.wholeText()?.trim().orEmpty())
                document.selectFirst(".series-alternative-title")?.let {
                    if (isNotEmpty()) append("\n\n")
                    append("Judul alternatif: ", it.text())
                }
            }
        }
    }

    // Chapters
    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> = response.asJsoup()
        .select("#seriesChapterList a.series-chapter-row")
        .map { element ->
            SChapter.create().apply {
                url = "/${element.lastPathSegment()}/"
                name = element.selectFirst(".series-chapter-name strong")!!.text()
                date_upload = (element.attr("data-date").toLongOrNull() ?: 0L) * 1000
            }
        }

    // Pages
    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/baca${chapter.url}"

    override fun pageListRequest(chapter: SChapter) = GET(getChapterUrl(chapter), headers)

    override fun pageListParse(response: Response): List<Page> = response.asJsoup()
        .select("#comic-reader-content img[data-reader-src]")
        .mapIndexed { i, image -> Page(i, imageUrl = image.absUrl("data-reader-src")) }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    private fun Element.lastPathSegment() = absUrl("href").toHttpUrl().encodedPathSegments.last { it.isNotEmpty() }

    companion object {
        private val SERIES_PATHS = setOf("komik", "manga")
    }
}
