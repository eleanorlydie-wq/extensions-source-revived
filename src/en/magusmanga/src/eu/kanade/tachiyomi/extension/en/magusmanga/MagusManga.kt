package eu.kanade.tachiyomi.extension.en.magusmanga

import eu.kanade.tachiyomi.multisrc.iken.GenreFilter
import eu.kanade.tachiyomi.multisrc.iken.Iken
import eu.kanade.tachiyomi.multisrc.iken.Options
import eu.kanade.tachiyomi.multisrc.iken.SelectFilter
import eu.kanade.tachiyomi.multisrc.iken.UrlPartFilter
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.rateLimit
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import kotlin.time.Duration.Companion.seconds

// The site replaced Iken's API with its own, but kept the series and chapter addresses.
class MagusManga :
    Iken(
        "Magus Manga",
        "en",
        "https://magustoon.org",
        "https://api.magustoon.org",
    ) {
    private val apiHost by lazy { apiUrl.toHttpUrl().host }

    private val preferences by getPreferencesLazy()

    // Moved from Keyoapp to Iken
    override val versionId = 3

    // The API allows 60 requests per 30 seconds and route
    override val client = network.client.newBuilder()
        .rateLimit(3, 2.seconds) { it.host == apiHost }
        .build()

    override val supportsRelatedMangas = false

    // Popular uses the second option, latest the first
    override val sortFilterKey = "sort"
    override val sortOptions: Options = listOf(
        "Latest" to "latest",
        "Popular" to "popular",
        "Newest" to "newest",
        "Alphabetical" to "alphabetical",
    )
    override val sortDirectionFilterKey = "order"
    override val statusFilterKey = "status"
    override val typeFilterKey = "type"
    override val genreFilterKey = "genre"

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (query.trim().length == 1) {
            return Observable.error(Exception("The search needs at least 2 characters"))
        }

        return super.fetchSearchManga(page, query, filters)
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val searchTerm = query.trim()
        val url = "$apiUrl/api/v1/series".toHttpUrl().newBuilder().apply {
            if (searchTerm.isNotEmpty()) {
                addPathSegment("search")
                addQueryParameter("q", searchTerm)
                addQueryParameter("perPage", "100")
            } else {
                filters.filterIsInstance<UrlPartFilter>().forEach { it.addUrlParameter(this) }
            }
            addQueryParameter("page", page.toString())
        }.build()

        // The API rejects empty filter values
        val emptyFilters = url.queryParameterNames.filter { url.queryParameter(it).isNullOrEmpty() }
        val finalUrl = url.newBuilder().apply {
            emptyFilters.forEach { removeAllQueryParameters(it) }
        }.build()

        return GET(finalUrl, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val data = response.parseAs<SeriesPageDto>()
        return MangasPage(data.data.filterNot { it.isNovel }.map { it.toSManga() }, data.next != null)
    }

    override fun getFilterList(): FilterList = FilterList(
        listOf(Filter.Header("Filters are ignored with a text search")) + super.getFilterList().map {
            // The API accepts a single genre
            if (it is GenreFilter) SingleGenreFilter(it.name, genreFilterKey, genresList) else it
        },
    )

    private class SingleGenreFilter(name: String, key: String, genres: Options) : SelectFilter(name, key, listOf("All" to "") + genres)

    override fun genresRequest(): Request = GET("$apiUrl/api/v1/series/genres", headers)

    override fun parseGenres(response: Response): Options = response.parseAs<List<GenreDto>>().map { it.name to it.slug }

    override fun mangaDetailsRequest(manga: SManga): Request {
        val url = "$apiUrl/api/v1/series".toHttpUrl().newBuilder()
            .addPathSegment(manga.url.substringBeforeLast("#"))
            .build()
        return GET(url, headers)
    }

    override fun mangaDetailsParse(response: Response): SManga = response.parseAs<SeriesDto>().toSManga()

    override fun chapterListRequest(manga: SManga): Request = chapterListRequest(manga.url.substringBeforeLast("#"), null)

    private fun chapterListRequest(seriesSlug: String, cursor: String?): Request {
        val url = "$apiUrl/api/v2/series".toHttpUrl().newBuilder()
            .addPathSegment(seriesSlug)
            .addPathSegment("chapters")
            .addQueryParameter("limit", "100")
            .apply { cursor?.let { addQueryParameter("cursor", it) } }
            .build()
        return GET(url, headers)
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        // /api/v2/series/{slug}/chapters
        val seriesSlug = response.request.url.pathSegments[3]
        var data = response.parseAs<ChapterPageDto>()
        val chapters = data.data.toMutableList()

        while (true) {
            val cursor = data.nextCursor ?: break
            data = client.newCall(chapterListRequest(seriesSlug, cursor)).execute().parseAs()
            chapters += data.data
        }

        val showLocked = preferences.getBoolean(SHOW_LOCKED_CHAPTER_PREF_KEY, false)

        return chapters
            .filter { showLocked || !it.requiresPurchase }
            .map { it.toSChapter(seriesSlug) }
    }

    override fun pageListRequest(chapter: SChapter): Request {
        // /series/{slug}/{chapterSlug}#{id}
        val (seriesSlug, chapterSlug) = chapter.url.substringBeforeLast("#").removePrefix("/series/").split("/")
        val url = "$apiUrl/api/v1/series".toHttpUrl().newBuilder()
            .addPathSegment(seriesSlug)
            .addPathSegment("chapters")
            .addPathSegment(chapterSlug)
            .build()
        return GET(url, headers)
    }

    override fun pageListParse(response: Response): List<Page> {
        val data = response.parseAs<PageListDto>()

        if (data.requiresPurchase && data.images.isEmpty()) {
            throw Exception("Chapter locked (coins required)")
        }

        // Imported chapters list their pages out of order, the file names hold the real order
        val images = data.images.sortedBy { it.order }.map { it.url }
        val numbers = images.map { PAGE_NUMBER_REGEX.find(it.substringAfterLast("/"))?.groupValues?.get(1)?.toInt() }
        val sorted = if (null in numbers) images else images.zip(numbers).sortedBy { it.second }.map { it.first }

        return sorted.mapIndexed { index, url -> Page(index, imageUrl = url.replace(" ", "%20")) }
    }

    companion object {
        private val PAGE_NUMBER_REGEX = Regex("""^(?:page-)?(\d{1,6})(?=[._])""")
    }
}
