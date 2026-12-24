package eu.kanade.tachiyomi.extension.en.yaoihub

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.asObservableSuccess
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import rx.Observable
import kotlin.time.Duration.Companion.seconds

class Yaoihub : HttpSource() {

    override val name = "Yaoihub"

    override val baseUrl = "https://yaoihub.me"

    override val lang = "en"

    override val supportsLatest = true

    override val client = network.client.newBuilder()
        .rateLimit(1, 2.seconds) { it.host == HOST && it.pathSegments.first() !in IMAGE_FOLDERS }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // Entries keep the addresses of the old site (/manga/<slug>/) so that libraries and reading
    // history stay valid. Only the slugs are used for requests.
    private val SManga.slug get() = url.trim('/').substringAfterLast('/')

    // ============================== Popular ===============================
    override fun popularMangaRequest(page: Int) = GET(browseUrl(page).addQueryParameter("sort", "popular").build(), headers)

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val page = response.request.url.queryParameter("page")?.toIntOrNull() ?: 1
        val mangas = document.select("a[href^=/read/]:has(h3)").map(::mangaFromElement)
        val hasNextPage = document.selectFirst("a[href*=page=${page + 1}]") != null
        return MangasPage(mangas, hasNextPage)
    }

    private fun mangaFromElement(element: Element) = SManga.create().apply {
        url = "/manga/${element.attr("href").removePrefix("/read/")}/"
        title = element.selectFirst("h3")!!.text()
        thumbnail_url = element.selectFirst("img")?.absUrl("src")?.replace("/img/1920/", "/img/640/")
    }

    private fun browseUrl(page: Int): HttpUrl.Builder = "$baseUrl/manga".toHttpUrl().newBuilder()
        .addQueryParameter("page", page.toString())

    // =============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int) = GET(browseUrl(page).addQueryParameter("sort", "updated").build(), headers)

    override fun latestUpdatesParse(response: Response) = popularMangaParse(response)

    // =============================== Search ===============================
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        val url = query.trim().toHttpUrlOrNull() ?: return super.fetchSearchManga(page, query, filters)
        val slug = url.pathSegments.getOrNull(1)

        if (url.host !in LINK_HOSTS || slug.isNullOrEmpty()) {
            throw Exception("Unsupported url")
        }

        val entry = SManga.create().apply { this.url = "/manga/$slug/" }
        return fetchMangaDetails(entry).map { manga ->
            MangasPage(listOf(manga.apply { this.url = entry.url }), false)
        }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        if (query.isNotBlank()) {
            val url = "$baseUrl/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query.trim())
                .addQueryParameter("page", page.toString())
                .build()
            return GET(url, headers)
        }

        val url = browseUrl(page)
            .addQueryParameter("sort", filters.firstInstanceOrNull<SortFilter>()?.selected ?: "popular")

        filters.filterIsInstance<CheckBoxGroup>().forEach { group ->
            group.selected.forEach { url.addQueryParameter(group.param, it) }
        }

        return GET(url.build(), headers)
    }

    override fun searchMangaParse(response: Response) = popularMangaParse(response)

    override fun getFilterList() = FilterList(
        Filter.Header("Filters are ignored when searching by text"),
        SortFilter(),
        TypeFilter(),
        StatusFilter(),
        GenreFilter(),
    )

    // =============================== Details ==============================
    override fun getMangaUrl(manga: SManga) = "$baseUrl/read/${manga.slug}"

    override fun mangaDetailsRequest(manga: SManga) = GET(getMangaUrl(manga), headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        val series = document.selectFirst("script[type=application/ld+json]:containsData(ComicSeries)")!!.data().parseAs<SeriesDto>()
        val badges = document.selectFirst("main h1:not(.sr-only)")?.previousElementSibling()?.select("span")?.eachText().orEmpty()

        return series.toSManga().apply {
            genre = (badges.filter { it in TYPES } + series.genre).joinToString()
            status = badges.firstNotNullOfOrNull { STATUSES[it] } ?: SManga.UNKNOWN
        }
    }

    // ============================== Chapters ==============================
    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = client.newCall(chapterListRequest(manga))
        .asObservableSuccess()
        .map { response ->
            val chapterList = response.extractNextJs<ChapterListDto>() ?: throw Exception("Chapter list not found")
            chapterList.chapters
                .map { it.toSChapter(manga.slug) }
                .reversed()
        }

    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response) = throw UnsupportedOperationException()

    // =============================== Pages ================================
    override fun getChapterUrl(chapter: SChapter): String {
        val (mangaSlug, chapterSlug) = chapter.url.substringBefore('?').trim('/').split('/').takeLast(2)
        return "$baseUrl/read/$mangaSlug/$chapterSlug"
    }

    override fun pageListRequest(chapter: SChapter) = GET(getChapterUrl(chapter), headers)

    override fun pageListParse(response: Response): List<Page> {
        val reader = response.extractNextJs<ReaderDto>() ?: throw Exception("Pages not found")
        return reader.images
            .sortedBy { it.position }
            .mapIndexed { index, image -> Page(index, imageUrl = image.url) }
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    companion object {
        private const val HOST = "yaoihub.me"
        private val LINK_HOSTS = listOf(HOST, "yaoihub.org", "yaoihub.io")
        private val IMAGE_FOLDERS = listOf("uploads", "img")
        private val TYPES = listOf("Manga", "Manhwa", "Manhua", "Webtoon", "Comic")
        private val STATUSES = mapOf(
            "Ongoing" to SManga.ONGOING,
            "Completed" to SManga.COMPLETED,
            "On hiatus" to SManga.ON_HIATUS,
            "Cancelled" to SManga.CANCELLED,
        )
    }
}
