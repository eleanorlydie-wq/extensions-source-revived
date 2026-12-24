package eu.kanade.tachiyomi.extension.zh.creativecomic

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import rx.Observable
import java.io.IOException

class Creativecomic : HttpSource() {
    override val name: String = "CCC追漫台"
    override val lang: String = "zh-Hant"
    override val supportsLatest: Boolean = true
    override val baseUrl: String = "https://www.creative-comic.tw"
    private val apiUrl = "$baseUrl/api/v1"

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // Popular

    override fun popularMangaRequest(page: Int): Request = catalogRequest(page, "likes")

    override fun popularMangaParse(response: Response): MangasPage {
        val data = response.parseAs<CatalogPageDto>()
        return MangasPage(data.items.map { it.toSManga() }, data.page < data.totalPages)
    }

    private fun catalogRequest(page: Int, sort: String): Request {
        val url = "$apiUrl/comic-catalog".toHttpUrl().newBuilder()
            .addQueryParameter("category", "全部")
            .addQueryParameter("sort", sort)
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url, headers)
    }

    // Latest

    override fun latestUpdatesRequest(page: Int): Request = catalogRequest(page, "recent")

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // Search

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> = if (query.isBlank()) fetchLatestUpdates(page) else super.fetchSearchManga(page, query, filters)

    // The site has no search API, but sends all of its comics in one list
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$apiUrl/comics".toHttpUrl().newBuilder().fragment(query).build()
        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val words = response.request.url.fragment!!.trim().split(WHITESPACE_REGEX)
        val mangas = response.parseAs<ComicListDto>().items
            .filter { it.matches(words) }
            .sortedByDescending { it.updatedAt }
            .map { it.toSManga() }
        return MangasPage(mangas, false)
    }

    // Details

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/zh/comics/${manga.url}"

    override fun fetchMangaDetails(manga: SManga): Observable<SManga> = Observable.fromCallable {
        getComic(manga.url).toSManga().apply { initialized = true }
    }

    override fun mangaDetailsParse(response: Response): SManga = throw UnsupportedOperationException()

    // Chapters

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/zh/reader_comic/${chapter.url}"

    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = Observable.fromCallable {
        getComic(manga.url).chapters.map { it.toSChapter() }
    }

    override fun chapterListParse(response: Response): List<SChapter> = throw UnsupportedOperationException()

    private class CachedComic(val id: String, val data: ComicDto) {
        val fetchedAt = System.currentTimeMillis()
    }

    @Volatile
    private var lastComic: CachedComic? = null

    /** The site sends details and chapters in one answer, so both calls of the app share one request. */
    @Synchronized
    private fun getComic(id: String): ComicDto {
        lastComic?.takeIf { it.id == id && System.currentTimeMillis() - it.fetchedAt < COMIC_MAX_AGE }
            ?.let { return it.data }

        val data = client.newCall(GET("$apiUrl/comics/$id", headers)).execute().parseOrThrow<ComicDto>()
        lastComic = CachedComic(id, data)
        return data
    }

    // Pages

    override fun fetchPageList(chapter: SChapter): Observable<List<Page>> = Observable.fromCallable {
        val pages = try {
            val comicId = findComicId(chapter.url)
            val path = "comics/$comicId/chapters/${chapter.url}"
            getSession(path).pages.mapIndexed { index, _ ->
                // The addresses of the images expire, they are looked up in imageRequest
                Page(index, path, "$baseUrl/zh/comics/$comicId/${chapter.url}#${index + 1}")
            }
        } catch (e: Exception) {
            // The site only says "not readable" for chapters that have to be bought
            if (e is IOException || !chapter.name.startsWith(LOCK)) throw e
            throw Exception("付費章節，請到網站購買並閱讀 (${e.message})")
        }
        if (pages.isEmpty()) throw Exception("此章節沒有任何頁面")
        pages
    }

    override fun pageListParse(response: Response): List<Page> = throw UnsupportedOperationException()

    private val noRedirectClient by lazy { client.newBuilder().followRedirects(false).build() }

    /** Only the id of the chapter is saved, its short address leads to /zh/comics/{comic}/{chapter}. */
    private fun findComicId(chapterId: String): String {
        lastComic?.takeIf { comic -> comic.data.chapters.any { it.id == chapterId } }
            ?.let { return it.id }

        return noRedirectClient.newCall(GET("$baseUrl/zh/reader_comic/$chapterId", headers)).execute().use { response ->
            response.header("Location")
                ?.let { response.request.url.resolve(it) }
                ?.pathSegments
                ?.takeIf { it.size > 3 && it[1] == "comics" && it[3] == chapterId }
                ?.get(2)
                ?: throw Exception("此章節目前無法閱讀 (HTTP ${response.code})")
        }
    }

    // Images

    override fun imageRequest(page: Page): Request = GET(getImageUrl(page.url, page.index), headers)

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    private class ReaderSession(data: SessionDto) {
        val pages = data.pages.sortedBy { it.sequence }
        val ticket = data.ticket
        val batchSize = data.batch.images.size.coerceAtLeast(1)
        val images = data.batch.images.associateTo(HashMap()) { it.id to it.url }
        val expiresAt = System.currentTimeMillis() + data.batch.validForMs - EXPIRY_MARGIN
    }

    private val sessions = HashMap<String, ReaderSession>()

    private fun getSession(path: String): ReaderSession = synchronized(sessions) {
        sessions.values.removeAll { it.expiresAt < System.currentTimeMillis() }
        sessions.getOrPut(path) {
            ReaderSession(apiPost("$path/reader/session", "{}".toRequestBody(JSON_MEDIA_TYPE)))
        }
    }

    /** The site gives out the addresses of the images in groups, the first one comes with the session. */
    private fun getImageUrl(path: String, index: Int): String = synchronized(sessions) {
        val session = getSession(path)
        val page = session.pages.getOrNull(index) ?: throw Exception(PAGE_NOT_FOUND)
        if (page.id !in session.images) {
            val start = session.pages[index - index % session.batchSize].sequence
            val body = BatchRequestDto(session.ticket, start).toJsonRequestBody()
            val batch = try {
                apiPost<BatchDto>("$path/reader/batch", body)
            } catch (e: Exception) {
                sessions.remove(path) // A retry starts with a new session
                throw e
            }
            batch.images.associateTo(session.images) { it.id to it.url }
        }
        session.images[page.id] ?: throw Exception(PAGE_NOT_FOUND)
    }

    // Utilities

    private inline fun <reified T> apiPost(path: String, body: RequestBody): T = client.newCall(POST("$apiUrl/$path", headers, body)).execute().parseOrThrow()

    private inline fun <reified T> Response.parseOrThrow(): T {
        if (!isSuccessful) {
            val message = use { runCatching { it.parseAs<ErrorDto>().message }.getOrNull() }
            throw Exception(message ?: "HTTP error $code")
        }
        return parseAs()
    }

    companion object {
        private const val COMIC_MAX_AGE = 10_000L
        private const val EXPIRY_MARGIN = 30_000L
        private const val PAGE_NOT_FOUND = "找不到此頁，請重新開啟章節"
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
        private val WHITESPACE_REGEX = Regex("""\s+""")
    }
}
