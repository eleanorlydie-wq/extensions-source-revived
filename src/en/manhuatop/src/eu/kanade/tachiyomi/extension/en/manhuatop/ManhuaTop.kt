package eu.kanade.tachiyomi.extension.en.manhuatop

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class ManhuaTop : HttpSource() {

    override val name = "ManhuaTop"

    override val baseUrl = "https://manhuatop.org"

    override val lang = "en"

    override val supportsLatest = true

    override val client = network.client.newBuilder()
        .rateLimit(4) { it.encodedPath.startsWith("/api/") }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // Popular

    override fun popularMangaRequest(page: Int): Request = searchMangaRequest(page, "", FilterList(SortFilter("views")))

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // Latest

    override fun latestUpdatesRequest(page: Int): Request = searchMangaRequest(page, "", FilterList(SortFilter("latest_update")))

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // Search

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (!query.startsWith("https://")) return super.fetchSearchManga(page, query, filters)

        val url = query.toHttpUrl()
        val slug = url.pathSegments.getOrNull(1).orEmpty()
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manhua" || slug.isEmpty()) {
            throw Exception("Unsupported url")
        }

        val manga = SManga.create().apply { this.url = "/manhua/$slug/" }
        return fetchMangaDetails(manga).map {
            it.url = manga.url
            MangasPage(listOf(it), false)
        }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val keyword = query.trim()
        if (keyword.length == 1) {
            throw Exception("Search query must be at least 2 characters")
        }

        val listing = baseUrl.toHttpUrl().newBuilder().apply {
            if (keyword.isNotEmpty()) {
                addPathSegment("search").addPathSegment(keyword).addPathSegment("")
                if (page > 1) addQueryParameter("page", page.toString())
            } else {
                addPathSegment("series").addPathSegment("")
                if (page > 1) addPathSegment("page").addPathSegment(page.toString()).addPathSegment("")
            }
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
        }.build()

        return apiRequest("discovery", listing)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val discovery = response.parseAs<DiscoveryDto>()
        return MangasPage(discovery.items.map { it.toSManga() }, discovery.hasMore)
    }

    // Details

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            title = document.selectFirst("h1#manga-title")!!.text()
            thumbnail_url = document.selectFirst(".detail-cover img")?.absUrl("src")
            author = document.metadata("Author").joinToString().ifEmpty { null }
            artist = document.metadata("Artist").joinToString().ifEmpty { null }
            genre = (document.metadata("Type") + document.select(".genre-chips a, .tags-chips a").eachText())
                .distinctBy(String::lowercase)
                .joinToString()
            status = when (document.selectFirst(".detail-stats .status-badge")?.text()?.lowercase()) {
                "ongoing" -> SManga.ONGOING
                "completed" -> SManga.COMPLETED
                "on hold" -> SManga.ON_HIATUS
                "canceled" -> SManga.CANCELLED
                else -> SManga.UNKNOWN
            }
            val synopsis = document.selectFirst(".rich-content.synopsis")?.wholeText()
                ?.lines()?.joinToString("\n") { it.trim() }
                ?.replace(BLANK_LINES, "\n\n")?.trim()
            val altNames = document.selectFirst("p.alternative-title")?.text()
                ?.takeIf { it.isNotEmpty() }
                ?.let { "Alternative Names: $it" }
            description = listOfNotNull(synopsis, altNames).joinToString("\n\n")
        }
    }

    // "Updating" is the site's placeholder value
    private fun Document.metadata(name: String): List<String> = select(".metadata-list dt:matchesOwn(^$name$) + dd a").eachText()
        .filterNot { it == "Updating" }

    // Chapters

    override fun chapterListRequest(manga: SManga): Request = chapterListRequest(getMangaUrl(manga).toHttpUrl(), 1)

    private fun chapterListRequest(mangaUrl: HttpUrl, page: Int): Request {
        val listing = mangaUrl.newBuilder()
            .query(null)
            .addQueryParameter("tab", "chapters")
            .addQueryParameter("chapter_page", page.toString())
            .build()
        return apiRequest("reader", listing, "chapters")
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val mangaUrl = (baseUrl + response.request.url.queryParameter("path")!!).toHttpUrl()
        val firstPage = response.parseAs<ChaptersDto>()
        val chapters = firstPage.items.toMutableList()
        if (firstPage.hasMore) {
            val lastPage = (firstPage.total + firstPage.items.size - 1) / firstPage.items.size
            // Long titles have more than 70 pages, load a few of them at a time
            (2..lastPage).chunked(4).forEach { pages ->
                chapters += runBlocking {
                    pages.map { page ->
                        async(Dispatchers.IO) {
                            client.newCall(chapterListRequest(mangaUrl, page)).execute().use {
                                if (!it.isSuccessful) throw Exception("HTTP error ${it.code}")
                                it.parseAs<ChaptersDto>().items
                            }
                        }
                    }.awaitAll().flatten()
                }
            }
        }

        // Chapters without a path are shown as "Reader link unavailable", some others are listed twice
        return chapters.filter { it.path != null }
            .distinctBy { it.path }
            .map { chapter ->
                SChapter.create().apply {
                    // Same address as the chapters already saved in libraries
                    url = "$baseUrl${chapter.path}$CHAPTER_SUFFIX"
                    name = listOfNotNull(chapter.title, chapter.extra?.takeIf(String::isNotBlank)).joinToString(" - ")
                    date_upload = dateFormat.tryParse(chapter.date)
                }
            }
    }

    override fun getChapterUrl(chapter: SChapter): String = chapter.url.substringBefore("?")

    // Pages

    override fun pageListRequest(chapter: SChapter): Request = apiRequest("reader", getChapterUrl(chapter).toHttpUrl(), "content")

    override fun pageListParse(response: Response): List<Page> = response.parseAs<ContentDto>().images
        .mapIndexed { index, image -> Page(index, imageUrl = image.url) }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // Filters

    private var genresList: List<Pair<String, String>> = emptyList()
    private var fetchGenresAttempts = 0

    private fun fetchGenres() {
        if (genresList.isNotEmpty() || fetchGenresAttempts >= 3) return
        fetchGenresAttempts++
        try {
            val terms = mutableListOf<TermDto>()
            var page = 1
            do {
                val result = client.newCall(GET("$baseUrl/api/genres?page=${page++}", headers)).execute().parseAs<GenresDto>()
                terms += result.terms
            } while (result.hasMore)
            // The site also lists genres without titles
            genresList = terms.filter { it.count > 0 }.map { it.name to it.id }.sortedBy { it.first.lowercase() }
        } catch (_: Exception) {
        }
    }

    override fun getFilterList(): FilterList {
        CoroutineScope(Dispatchers.IO).launch { fetchGenres() }

        return FilterList(
            SortFilter(),
            TypeFilter(),
            StatusFilter(),
            if (genresList.isEmpty()) {
                Filter.Header("Press 'Reset' to load the genres")
            } else {
                GenreFilter(genresList)
            },
        )
    }

    // The API takes the address of the page it serves
    private fun apiRequest(endpoint: String, page: HttpUrl, resource: String? = null): Request {
        val url = "$baseUrl/api/$endpoint".toHttpUrl().newBuilder().apply {
            resource?.let { addQueryParameter("resource", it) }
            addQueryParameter("path", page.encodedPath + page.encodedQuery?.let { "?$it" }.orEmpty())
        }.build()
        return GET(url, headers)
    }

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    companion object {
        private const val CHAPTER_SUFFIX = "?style=list"
        private val BLANK_LINES = Regex("""\n{3,}""")
    }
}
