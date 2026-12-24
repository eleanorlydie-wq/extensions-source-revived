package eu.kanade.tachiyomi.extension.en.arvenscans

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class VortexScans :
    HttpSource(),
    ConfigurableSource {

    override val name = "Vortex Scans"
    override val baseUrl = "https://vortexscans.org"
    private val apiUrl = "https://api.vortexscans.org"
    override val lang = "en"
    override val supportsLatest = true

    private val preferences by getPreferencesLazy()

    private val baseHost = baseUrl.toHttpUrl().host
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ENGLISH).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val showLockedChapters
        get() = preferences.getBoolean(SHOW_LOCKED_CHAPTERS_PREF_KEY, SHOW_LOCKED_CHAPTERS_DEFAULT)

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    private val apiHeaders: Headers by lazy {
        headersBuilder()
            .set("Accept", "application/json, text/plain, */*")
            .set("Origin", baseUrl)
            .build()
    }

    // ========================= Popular =========================

    override fun popularMangaRequest(page: Int): Request = queryRequest(
        page = page,
        query = "",
        orderBy = POPULAR_ORDER_BY,
        orderDirection = ORDER_DESC,
    )

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ========================= Latest =========================

    override fun latestUpdatesRequest(page: Int): Request = queryRequest(
        page = page,
        query = "",
        orderBy = LATEST_ORDER_BY,
        orderDirection = ORDER_DESC,
    )

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // ========================= Search =========================

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (page == 1) {
            val deepLink = parseDeepLink(query, baseHost)
            if (deepLink != null) {
                val summary = findPostBySlug(deepLink.mangaSlug)
                    ?: throw Exception("Series not found")

                val manga = summary.toSMangaSummary()

                return fetchMangaDetails(manga)
                    .map { MangasPage(listOf(it), false) }
            }
        }

        return super.fetchSearchManga(page, query, filters)
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = queryRequest(
        page = page,
        query = query.trim(),
        filters = filters.filterIsInstance<UrlPartFilter>(),
    )

    override fun searchMangaParse(response: Response): MangasPage {
        val payload = response.parseAs<SearchResponseDto>()
        val currentPage = response.request.url.queryParameter("page")?.toIntOrNull() ?: 1
        val hasNextPage = payload.totalCount > (currentPage * PER_PAGE)

        val mangas = payload.posts.filterNot { it.isNovel }.map { it.toSMangaSummary() }
        return MangasPage(mangas, hasNextPage)
    }

    // ========================= Filters =========================

    override fun getFilterList() = FilterList(
        StatusFilter("Status", STATUS_FILTER_KEY, STATUS_OPTIONS),
        TypeFilter("Type", TYPE_FILTER_KEY, TYPE_OPTIONS),
        SortFilter("Sort by", SORT_FILTER_KEY, SORT_OPTIONS),
        SortDirectionFilter("Sort direction", SORT_DIRECTION_FILTER_KEY, SORT_DIRECTION_OPTIONS),
        GenreFilter("Genres", GENRE_OPTIONS),
    )

    // ========================= Details =========================

    override fun getMangaUrl(manga: SManga): String {
        val slug = extractMangaSlug(manga.url)
        return "$baseUrl/$SERIES_PATH_SEGMENT/$slug"
    }

    override fun mangaDetailsRequest(manga: SManga): Request = postRequest(resolvePostId(manga))

    override fun mangaDetailsParse(response: Response): SManga {
        val payload = response.parseAs<PostResponseDto>()
        return payload.post.toSMangaDetailsModel()
    }

    // ========================= Chapters =========================

    override fun getChapterUrl(chapter: SChapter): String {
        val slugs = extractChapterSlugs(chapter.url)
            ?: return "$baseUrl/$SERIES_PATH_SEGMENT/${chapter.url.substringBefore('#').trim('/')}"

        return "$baseUrl/$SERIES_PATH_SEGMENT/${slugs.first}/${slugs.second}"
    }

    // The post endpoint no longer lists the chapters, they are served from their own paged endpoint.
    override fun chapterListRequest(manga: SManga): Request = chaptersRequest(resolvePostId(manga), 0)

    override fun chapterListParse(response: Response): List<SChapter> {
        val postId = response.request.url.queryParameter("postId")!!.toInt()
        var payload = response.parseAs<ChapterPageDto>()
        val chapters = payload.post.chapters.toMutableList()

        while (payload.post.chapters.isNotEmpty() && chapters.size < payload.totalChapterCount) {
            payload = client.newCall(chaptersRequest(postId, chapters.size)).execute().parseAs<ChapterPageDto>()
            chapters += payload.post.chapters
        }

        return chapters
            .filter { chapter ->
                showLockedChapters || (chapter.isAccessible != false && chapter.isLocked != true)
            }
            .map { it.toSChapterModel(dateFormat) }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_CHAPTERS_PREF_KEY
            title = "Show inaccessible chapters"
            summaryOn = "Locked/inaccessible chapters will be shown in the chapter list."
            summaryOff = "Locked/inaccessible chapters will be hidden from the chapter list."
            setDefaultValue(SHOW_LOCKED_CHAPTERS_DEFAULT)
        }.also(screen::addPreference)
    }

    // ========================= Pages =========================

    // The chapter endpoint answers 401 "open the chapter on the website", so read the public chapter page.
    override fun pageListRequest(chapter: SChapter): Request = GET(getChapterUrl(chapter), headers)

    override fun pageListParse(response: Response): List<Page> {
        val images = response.asJsoup().select("img[data-reader-page-image], .comic-images-wrapper img")
        if (images.isEmpty()) {
            throw Exception(LOCKED_CHAPTER_MESSAGE)
        }

        return images.mapIndexed { index, image ->
            Page(index = index, imageUrl = image.absUrl("src"))
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    private fun queryRequest(
        page: Int,
        query: String,
        orderBy: String? = null,
        orderDirection: String? = null,
        filters: List<UrlPartFilter> = emptyList(),
    ): Request {
        val url = apiUrl.toHttpUrl().newBuilder().apply {
            encodedPath(API_QUERY_PATH)
            addQueryParameter("page", page.toString())
            addQueryParameter("perPage", PER_PAGE.toString())
            addQueryParameter("searchTerm", query)

            filters.forEach { it.addUrlParameter(this) }

            if (!orderBy.isNullOrBlank()) {
                setQueryParameter(SORT_FILTER_KEY, orderBy)
            }

            if (!orderDirection.isNullOrBlank()) {
                setQueryParameter(SORT_DIRECTION_FILTER_KEY, orderDirection)
            }
        }.build()

        return GET(url, apiHeaders)
    }

    private fun postRequest(postId: Int): Request {
        val url = apiUrl.toHttpUrl().newBuilder().apply {
            encodedPath(API_POST_PATH)
            addQueryParameter("postId", postId.toString())
        }.build()

        return GET(url, apiHeaders)
    }

    private fun chaptersRequest(postId: Int, skip: Int): Request {
        val url = apiUrl.toHttpUrl().newBuilder().apply {
            encodedPath(API_CHAPTERS_PATH)
            addQueryParameter("postId", postId.toString())
            addQueryParameter("skip", skip.toString())
            addQueryParameter("take", CHAPTER_PAGE_SIZE.toString())
            addQueryParameter("order", ORDER_DESC)
        }.build()

        return GET(url, apiHeaders)
    }

    private fun resolvePostId(manga: SManga): Int {
        manga.url.substringAfter('#', "").toIntOrNull()?.let { return it }

        val slug = extractMangaSlug(manga.url)
        val summary = findPostBySlug(slug)
        return summary?.id ?: throw Exception("Unable to resolve series id")
    }

    private fun findPostBySlug(slug: String): PostSummaryDto? {
        val normalizedSlug = slug.trim().trim('/').lowercase()
        val terms = buildSlugSearchTerms(normalizedSlug)

        for (term in terms) {
            try {
                client.newCall(queryRequest(page = 1, query = term)).execute().use { response ->
                    if (response.isSuccessful) {
                        val payload = response.parseAs<SearchResponseDto>()
                        val post = payload.posts.firstOrNull { it.slug.equals(normalizedSlug, ignoreCase = true) }
                        if (post != null) {
                            return post
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return null
    }
}
