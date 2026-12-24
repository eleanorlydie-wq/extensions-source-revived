package eu.kanade.tachiyomi.extension.id.komikcast

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.rateLimit
import keiyoushi.utils.extractNextJs
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

class VoraToon : HttpSource() {

    // Formerly "Komik Cast"
    override val id = 972717448578983812

    override val name = "VoraToon"

    override val baseUrl = "https://voratoon.co"

    override val lang = "id"

    override val supportsLatest = true

    private val baseHost = baseUrl.toHttpUrl().host

    override val client = network.client.newBuilder()
        .rateLimit(3) { it.host == baseHost }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Accept-language", "en-US,en;q=0.9,id;q=0.8")
        .set("Referer", "$baseUrl/")

    private val rscHeaders by lazy {
        headersBuilder()
            .set("Accept", "*/*")
            .set("RSC", "1")
            .build()
    }

    // Asks the site for the page data alone instead of the full HTML page.
    // Without the "_rsc" parameter every request is answered with a redirect first.
    private fun rscRequest(url: HttpUrl): Request = GET(url.newBuilder().addQueryParameter("_rsc", null).build(), rscHeaders)

    // ============================== Popular ===============================

    override fun popularMangaRequest(page: Int) = seriesRequest(page, "popular")

    override fun popularMangaParse(response: Response) = parseSeriesList(response)

    // ============================== Latest ================================

    override fun latestUpdatesRequest(page: Int) = seriesRequest(page, "new")

    override fun latestUpdatesParse(response: Response) = parseSeriesList(response)

    private fun seriesRequest(page: Int, sort: String): Request {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", sort)
            .build()
        return rscRequest(url)
    }

    private fun parseSeriesList(response: Response): MangasPage {
        val result = response.extractNextJs<SeriesListResponse> {
            it is JsonObject && "series" in it && "seriesMeta" in it
        } ?: throw Exception("Series list not found")
        val hasNextPage = result.seriesMeta?.let { (it.page ?: 0) < (it.lastPage ?: 0) } ?: false
        return MangasPage(result.series.map { it.toSManga() }, hasNextPage)
    }

    // ============================== Search ================================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
        if (query.isNotEmpty()) {
            url.addQueryParameter("q", query)
        }
        filters.filterIsInstance<UriQueryFilter>().forEach { it.addToQuery(url) }
        return rscRequest(url.build())
    }

    override fun searchMangaParse(response: Response) = parseSeriesList(response)

    override fun getFilterList() = FilterList(
        SortFilter(),
        StatusFilter(),
        FormatFilter(),
        TypeFilter(),
        GenreFilter(),
    )

    // ============================== Details ===============================

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.getSlug(baseUrl)}"

    override fun mangaDetailsRequest(manga: SManga) = rscRequest(getMangaUrl(manga).toHttpUrl())

    override fun mangaDetailsParse(response: Response): SManga = response.parseSeries().series.first().toSManga()

    private fun Response.parseSeries() = extractNextJs<SeriesDetailResponse> {
        it is JsonObject && "series" in it && "chapters" in it
    } ?: throw Exception("Series not found")

    // ============================== Chapters ==============================

    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val slug = response.request.url.pathSegments[1]
        return response.parseSeries().chapters.map { it.toSChapter(slug) }
    }

    // ============================== Pages =================================

    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, index) = chapter.getSlugAndIndex(baseUrl)
        return "$baseUrl/series/$slug/chapter/$index"
    }

    override fun pageListRequest(chapter: SChapter) = rscRequest(getChapterUrl(chapter).toHttpUrl())

    override fun pageListParse(response: Response): List<Page> {
        val result = response.extractNextJs<ChapterDetailResponse> {
            it is JsonObject && "chapter" in it
        } ?: throw Exception("Chapter not found")
        return result.chapter.toPageList().ifEmpty { throw Exception("No pages found") }
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()
}
