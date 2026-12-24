package eu.kanade.tachiyomi.extension.es.lmtoonline

import eu.kanade.tachiyomi.network.GET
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import kotlin.time.Duration.Companion.seconds

class Lmtos : HttpSource() {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    override val name = "Lmtos"

    override val baseUrl = "https://nanaseproject.com"

    override val lang = "es"

    override val supportsLatest = true

    override val client = super.client.newBuilder()
        .rateLimit(3, 1.seconds) { it.host == baseUrlHost }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    override fun popularMangaRequest(page: Int) = GET("$baseUrl/destacados", headers)

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("section > a.group").map { element ->
            SManga.create().apply {
                thumbnail_url = element.selectFirst("img")?.attr("abs:src")
                title = element.selectFirst("div > h3")!!.ownText()
                url = element.attr("href").removeSuffix("/").substringAfterLast("/")
            }
        }
        return MangasPage(mangas, false)
    }

    override fun latestUpdatesRequest(page: Int) = searchMangaRequest(page, "", FilterList(OrderFilter(listOf("" to "recent"))))

    override fun latestUpdatesParse(response: Response) = searchMangaParse(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/series".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.firstInstanceOrNull<GenreFilter>()?.state
                ?.filter { it.state }
                ?.forEach { addQueryParameter("genre", it.name) }
            addFilter("status", filters.firstInstanceOrNull<StatusFilter>())
            addFilter("demographic", filters.firstInstanceOrNull<DemographicFilter>())
            addFilter("type", filters.firstInstanceOrNull<TypeFilter>())
            addFilter("adult", filters.firstInstanceOrNull<NsfwFilter>())
            addFilter("sort", filters.firstInstanceOrNull<OrderFilter>())
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        return GET(url, headers)
    }

    private fun HttpUrl.Builder.addFilter(name: String, filter: SelectFilter?) {
        filter?.selected?.takeIf { it.isNotEmpty() }?.let { addQueryParameter(name, it) }
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val result = response.extractNextJs<MangaList>()
            ?: throw Exception("No se pudo leer la lista de mangas")
        return MangasPage(result.mangas.map { it.toSManga() }, result.hasNextPage)
    }

    override fun getFilterList() = getFilters()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun mangaDetailsRequest(manga: SManga): Request = GET("$baseUrl/manga/${manga.url}", headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val result = response.extractNextJs<MangaDetails>()
            ?: throw Exception("No se pudieron leer los detalles del manga")
        return result.manga.toSManga()
    }

    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val result = response.extractNextJs<ChapterList>()
            ?: throw Exception("No se pudo leer la lista de capítulos")
        val mangaSlug = result.manga.slug
        return result.chapters.map { it.toSChapter(mangaSlug) }
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url}"

    override fun pageListRequest(chapter: SChapter): Request = GET("$baseUrl/manga/${chapter.url}", headers)

    override fun pageListParse(response: Response): List<Page> {
        val result = response.extractNextJs<ChapterPages>()
        val pages = result?.chapter?.pages.orEmpty()
        if (pages.isEmpty()) throw Exception("No se encontraron páginas en este capítulo")
        return pages.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()
}
