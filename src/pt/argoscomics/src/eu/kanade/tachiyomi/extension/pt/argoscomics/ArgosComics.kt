package eu.kanade.tachiyomi.extension.pt.argoscomics

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.toJsonRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

class ArgosComics : HttpSource() {

    override val name: String = "Argos Comics"

    override val baseUrl: String = "https://aniargos.com"

    override val lang: String = "pt-BR"

    override val supportsLatest: Boolean = true

    override val versionId: Int = 2

    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    override val client: OkHttpClient = network.client.newBuilder()
        .addInterceptor(::actionIdInterceptor)
        .rateLimit(3, 2.seconds) { it.host == baseUrlHost && "/_next/static/" !in it.encodedPath }
        .build()

    private val rscHeaders by lazy {
        headersBuilder().set("rsc", "1").build()
    }

    // ======================== Action ids =============================

    // The id of a server action changes when the site is redeployed, so requests
    // carry the name of the action and the current id is read from the site's scripts.
    private val actionIds = ConcurrentHashMap<String, String>()

    private fun actionIdInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val action = request.header("Next-Action") ?: return chain.proceed(request)

        fun proceedWith(id: String) = chain.proceed(request.newBuilder().header("Next-Action", id).build())

        actionIds[action]?.let { id ->
            val response = proceedWith(id)
            if (response.code != 404) return response
            response.close()
            actionIds.remove(action)
        }

        val id = findActionId(chain, action)
        actionIds[action] = id
        return proceedWith(id)
    }

    private fun findActionId(chain: Interceptor.Chain, action: String): String {
        val document = chain.proceed(GET(chain.request().url, headers)).use {
            if (it.request.url.encodedPath == "/login") throw IOException("Login to read")
            it.asJsoup()
        }
        val idRegex = Regex("""createServerReference\)?\("(\w+)"[^)]*"$action"\)""")

        // The scripts of the page itself come after the shared ones
        return document.select("script[src*=/chunks/]:not([nomodule]):not([id])").reversed()
            .firstNotNullOfOrNull { script ->
                val code = chain.proceed(GET(script.absUrl("src"), headers)).use { it.body.string() }
                idRegex.find(code)?.groupValues?.get(1)
            }
            ?: throw IOException("Id of the action '$action' not found")
    }

    // ======================== Popular =============================

    override fun popularMangaRequest(page: Int): Request {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("projetos")
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url, rscHeaders)
    }

    override fun popularMangaParse(response: Response): MangasPage = response.extractNextJs<MangasListDto>()!!.toMangasPage()

    // ======================== Latest =============================

    override fun latestUpdatesRequest(page: Int): Request = GET(baseUrl, rscHeaders)

    override fun latestUpdatesParse(response: Response): MangasPage = response.extractNextJs<LatestMangas>()!!.toMangasPage()

    // ======================== Search =============================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val searchHeaders = headers.newBuilder()
            .set("Next-Action", SEARCH_ACTION)
            .build()
        val payload = listOf(query).toJsonRequestBody()
        return POST(baseUrl, searchHeaders, payload)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val dto = response.extractNextJs<List<MangaDto>>() ?: emptyList()
        return MangasPage(dto.map(MangaDto::toSManga), false)
    }

    // ======================== Details =============================

    override fun getMangaUrl(manga: SManga) = "$baseUrl${manga.url}"

    override fun mangaDetailsRequest(manga: SManga): Request {
        val url = getMangaUrl(manga)
        val payload = url.toHttpUrl().pathSegments.toJsonRequestBody()
        val detailsHeaders = headers.newBuilder()
            .set("Next-Action", DETAILS_ACTION)
            .build()
        return POST(url, detailsHeaders, payload)
    }

    override fun mangaDetailsParse(response: Response): SManga = response.extractNextJs<MangaDetailsDto>()!!.toSManga()

    // ======================== Chapters =============================

    override fun chapterListRequest(manga: SManga): Request {
        val chaptersHeaders = headers.newBuilder()
            .set("Next-Action", CHAPTERS_ACTION)
            .build()
        return mangaDetailsRequest(manga).newBuilder()
            .headers(chaptersHeaders)
            .build()
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val pathSegment = response.request.url.toString().substringAfter(baseUrl)
        return response.extractNextJs<VolumeChapterDto>()!!.toChapterList(pathSegment)
    }

    // ======================== Pages =============================

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.url}"

    override fun pageListRequest(chapter: SChapter): Request {
        val segments = getChapterUrl(chapter).toHttpUrl().pathSegments
        val payload = listOf(segments.first(), segments.last()).toJsonRequestBody()
        val pagesHeaders = headers.newBuilder()
            .set("Next-Action", PAGES_ACTION)
            .build()
        return POST(getChapterUrl(chapter), pagesHeaders, payload)
    }

    override fun pageListParse(response: Response): List<Page> {
        if (response.request.url.encodedPath == "/login") error("Login to read")
        return response.extractNextJs<PagesDto>()!!.toPageList()
    }

    override fun imageUrlParse(response: Response) = ""

    companion object {
        private const val SEARCH_ACTION = "search"
        private const val CHAPTERS_ACTION = "getAllChapters"
        private const val DETAILS_ACTION = "getOne"
        private const val PAGES_ACTION = "getPages"
    }
}
