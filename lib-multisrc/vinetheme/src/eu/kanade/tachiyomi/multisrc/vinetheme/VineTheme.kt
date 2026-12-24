package eu.kanade.tachiyomi.multisrc.vinetheme

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.utils.extractNextJsRsc
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import rx.Observable

abstract class VineTheme(
    override val name: String,
    override val lang: String,
    override val baseUrl: String,
) : HttpSource(),
    ConfigurableSource {

    override val supportsLatest = true

    private val preferences: SharedPreferences by getPreferencesLazy()

    override val client = network.client.newBuilder()
        .addInterceptor(::followRscRedirect)
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    private val rscHeaders by lazy { headersBuilder().set("rsc", "1").build() }

    // The bare _rsc parameter keeps the site from redirecting to the full page
    private fun rscRequest(url: HttpUrl): Request = GET(url.newBuilder().addQueryParameter("_rsc", null).build(), rscHeaders)

    // An address that has changed answers 200 and names the new one inside the body
    private fun followRscRedirect(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.header("rsc") == null) return response

        val url = redirectRegex.find(response.peekBody(Long.MAX_VALUE).string())
            ?.let { request.url.resolve(it.groupValues[1]) }
            ?.takeIf { it.host == request.url.host }
            ?: return response
        response.close()
        return chain.proceed(request.newBuilder().url(url.newBuilder().addQueryParameter("_rsc", null).build()).build())
    }

    private fun sortedBy(value: String) = FilterList(SelectFilter("", "sort", listOf("" to value)))

    // Popular

    override fun popularMangaRequest(page: Int): Request = searchMangaRequest(page, "", sortedBy("popular"))

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // Latest

    override fun latestUpdatesRequest(page: Int): Request = searchMangaRequest(page, "", sortedBy("updated"))

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // Search

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (query.startsWith("https://")) {
            val mangaSlug = query.toHttpUrlOrNull()
                ?.takeIf { it.host == baseUrl.toHttpUrl().host }
                ?.pathSegments
                ?.takeIf { it.size > 2 && it[0] == "series" && it[1] == "comic" && it[2].isNotEmpty() }
                ?.get(2)
                ?: throw Exception("Unsupported url")
            return fetchMangaDetails(SManga.create().apply { url = mangaSlug })
                .map { MangasPage(listOf(it), false) }
        }

        return super.fetchSearchManga(page, query, filters)
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder().apply {
            addQueryParameter("limit", "24")
            addQueryParameter("contentMode", "comics")
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<UrlPartFilter>().forEach { it.addUrlParameter(this) }
            addQueryParameter("page", page.toString())
        }.build()
        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val result = response.parseAs<SeriesListDto>()
        return MangasPage(result.data.filterNot { it.isBlocked() }.map { it.toSManga(baseUrl) }, result.meta?.hasMore == true)
    }

    // Details

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/comic/${manga.url.substringBeforeLast("#")}"

    override fun mangaDetailsRequest(manga: SManga): Request = rscRequest(
        getMangaUrl(manga).toHttpUrl().newBuilder()
            .addQueryParameter("sort", "desc")
            .build(),
    )

    override fun mangaDetailsParse(response: Response): SManga {
        val body = response.body.string()
        val author = body
            .extractNextJsRsc<JsonLdDto> { element ->
                ((element as? JsonObject)?.get("__html") as? JsonPrimitive)?.content?.contains("\"@type\":\"Book\"") == true
            }
            ?.html?.parseAs<BookDto>()?.author?.name
        return body.extractDetails().series.toDetailedSManga(baseUrl, author)
    }

    private fun String.extractDetails(): DetailsDto = extractNextJsRsc<DetailsDto> { element ->
        // The novel version of a comic can have its own details on the same page
        val series = (element as? JsonObject)?.takeIf { "chapters" in it }?.get("series") as? JsonObject
        series != null && (series["type"] as? JsonPrimitive)?.content?.contains("NOVEL") != true
    }?.also { if (it.series.isBlocked()) throw Exception("This title is blocked") }
        ?: throw Exception("Series not found, open it in WebView")

    // Chapters

    override fun chapterListRequest(manga: SManga): Request = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val details = response.body.string().extractDetails()
        val chapters = details.chapters.toMutableList()
        for (page in 2..details.totalPages) {
            val url = response.request.url.newBuilder()
                .setQueryParameter("page", page.toString())
                .build()
            chapters += client.newCall(GET(url, rscHeaders)).execute().body.string().extractDetails().chapters
        }

        val showLocked = preferences.getBoolean(SHOW_LOCKED_CHAPTER_PREF_KEY, false)
        return chapters
            .filter { showLocked || !it.isLocked }
            .map { it.toSChapter(details.series) }
            .distinctBy { it.url }
    }

    // Pages

    // Stored as "/series/<slug>/chapter-<number>#<id>"
    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, chapterSlug) = chapter.url.substringBeforeLast("#").removePrefix("/series/").split("/")
        // Chapters saved from a site's previous platform may write 10.5 as "chapter-10-5"
        val number = numberRegex.find(chapterSlug)?.value?.replace('-', '.') ?: chapterSlug
        return "$baseUrl/series/comic/$slug/chapter/$number"
    }

    override fun pageListRequest(chapter: SChapter): Request = rscRequest(getChapterUrl(chapter).toHttpUrl())

    override fun pageListParse(response: Response): List<Page> {
        val pages = response.body.string()
            .extractNextJsRsc<ReaderDto> { element ->
                ((element as? JsonObject)?.get("chapter") as? JsonObject)?.contains("pages") == true
            }
            ?.chapter?.pages.orEmpty()
        if (pages.isEmpty()) throw Exception("No pages found")

        return pages.mapIndexed { index, page ->
            // Left empty when the chapter is locked
            val imageUrl = page.imageUrl?.takeIf { it.isNotEmpty() }
                ?: throw Exception("This chapter is locked. Check it in WebView")
            Page(index, imageUrl = response.request.url.resolve(imageUrl)!!.toString())
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // Filters

    private var genreList: GenreListDto? = null
    private var genreAttempts = 0

    private fun fetchGenres() {
        if (genreList != null || genreAttempts >= 3) return
        genreAttempts++
        CoroutineScope(Dispatchers.IO).launch {
            try {
                genreList = client.newCall(rscRequest("$baseUrl/series".toHttpUrl())).await().body.string()
                    .extractNextJsRsc<GenreListDto> { it is JsonObject && "tagTotal" in it }
            } catch (_: Exception) {
            }
        }
    }

    private fun List<GenreDto>.toOptions(): Options = filter { it.count != 0 && !it.isBlocked() }.map { it.name.trim() to it.slug }

    override fun getFilterList(): FilterList {
        fetchGenres()

        val filters = mutableListOf<Filter<*>>(
            SelectFilter("Sort", "sort", sortOptions),
            CheckBoxGroup("Type", "type", typeOptions),
            CheckBoxGroup("Status", "status", statusOptions),
            CheckBoxGroup("Origin", "origin", originOptions),
        )
        val genres = genreList
        if (genres != null) {
            filters += TriStateGroup("Genres", "genre", genres.genres.toOptions())
            filters += TriStateGroup("Tags", "tag", genres.tags.toOptions())
        } else {
            filters += Filter.Separator()
            filters += Filter.Header("Press 'Reset' to attempt to load the genres")
        }
        return FilterList(filters)
    }

    // Preferences

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_CHAPTER_PREF_KEY
            title = "Show locked chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val SHOW_LOCKED_CHAPTER_PREF_KEY = "pref_show_locked_chapters"
        private val redirectRegex = Regex("""NEXT_REDIRECT;\w+;([^;"]+);""")
        private val numberRegex = Regex("""\d+(?:[.-]\d+)?""")
    }
}
