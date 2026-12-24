package eu.kanade.tachiyomi.extension.pt.animexnovel

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import rx.Observable
import kotlin.collections.map
import kotlin.collections.plusAssign
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class AnimeXNovel : HttpSource() {

    override val name = "AnimeXNovel"

    override val baseUrl: String = "https://www.animexnovel.com"

    override val lang: String = "pt-BR"

    override val supportsLatest: Boolean = true

    override val versionId: Int = 2

    override val client: OkHttpClient = network.client.newBuilder()
        .readTimeout(1.minutes)
        .callTimeout(1.minutes)
        .rateLimit(3, 1.seconds)
        .build()

    // ========================== Popular ===================================

    private val popularFilter = FilterList(
        listOf(
            BoxList("", setOf("Mangá", "Manhwa", "Manhua").map { BoxValue("", it) }).apply {
                state.forEach { it.state = true }
            },
        ),
    )

    override fun popularMangaRequest(page: Int): Request = searchMangaRequest(page, "", popularFilter)

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ========================== Latest ====================================

    override fun latestUpdatesRequest(page: Int): Request = GET(baseUrl, headers)

    override fun latestUpdatesParse(response: Response): MangasPage {
        val mangas = response.asJsoup()
            .select("div:contains(Últimos Mangás) + .axn-piz-container .axn-piz-card")
            .map(::mangaFromElement)
        return MangasPage(mangas, hasNextPage = false)
    }

    // ========================== Search ====================================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val form = FormBody.Builder()
            .add("action", "axn_filter_obras")
            .add("posts_per_page", "21")
            .add("search", query.trim())
            .add("paged", page.toString())
            .apply {
                filters.filterIsInstance<BoxList>()
                    .also { filterList ->
                        filterList.find { it.name.contains("ordem", ignoreCase = true) }
                            ?.state?.find(CheckBox::state)?.let {
                                if (it.id.isBlank()) return@let
                                add("letra", it.id)
                            }
                    }
                    .filterNot { it.name.contains("ordem", ignoreCase = true) }
                    .flatMap(BoxList::state)
                    .filter { it.state && it.id.isNotBlank() }
                    .forEach { filter -> add("terms[]", filter.id) }
            }
            .build()
        return POST("$baseUrl/wp-admin/admin-ajax.php#$page", headers, form)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("a.axn-card").map(::mangaFromElement)
        val page = response.request.url.fragment!!.toInt()
        val lastPage = document.selectFirst("#axn-ajax-data")?.attr("data-max")?.toIntOrNull() ?: 1

        return MangasPage(mangas, hasNextPage = page < lastPage)
    }

    // ========================== Details ===================================

    override fun mangaDetailsParse(response: Response) = SManga.create().apply {
        val document = response.asJsoup()
        title = document.selectFirst("h1")!!.text()
        thumbnail_url = document.selectFirst("meta[property=og:image]")?.absUrl("content")
            ?.replaceFirst("http://", "https://")
        author = document.selectFirst("li:matches(^Autora?:)")?.text()?.substringAfter(":")?.trim()
        artist = document.selectFirst("li:matches(^Arte:)")?.text()?.substringAfter(":")?.trim()

        // Written by hand on the site, so it can be missing or broken
        runCatching { document.selectFirst("#axn-data")?.data()?.parseAs<MangaDto>() }.getOrNull()?.let {
            genre = it.genres
            description = it.description
            status = it.status
        }

        setUrlWithoutDomain(document.location())
    }

    // ========================== Chapters ==================================

    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = Observable.fromCallable {
        val document = client.newCall(mangaDetailsRequest(manga))
            .execute().also(::checkResponse).asJsoup()

        val category = document.selectFirst("[data-categoria]")
            ?.attr("data-categoria")
            ?: throw Exception("Lista de capítulos não encontrada no site")

        val url = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
            .addQueryParameter("categories", category)
            .addQueryParameter("orderby", "date")
            .addQueryParameter("order", "desc")
            .addQueryParameter("per_page", "100")
            .addQueryParameter("_fields", "title,date,slug")

        val chapterList = mutableListOf<SChapter>()
        var page = 1
        while (true) {
            url.setQueryParameter("page", page.toString())
            val response = client.newCall(GET(url.build(), headers))
                .execute().also(::checkResponse)
            val lastPage = response.header("X-WP-TotalPages")?.toIntOrNull()
            val posts = response.parseAs<List<ChapterDto>>()
            chapterList += posts.toChapters()
            // Without the header, a full page means that there can be another one
            if (lastPage?.let { page >= it } ?: (posts.size < 100)) break
            page++
        }
        chapterList
    }

    override fun chapterListParse(response: Response): List<SChapter> = response.parseAs<List<ChapterDto>>().toChapters()

    private fun List<ChapterDto>.toChapters(): List<SChapter> = map(ChapterDto::toSChapter)
        .filter { chapterSlugRegex.containsMatchIn(it.url) }

    // The category also contains the post of the series itself
    private val chapterSlugRegex = Regex("""capitulo|-ch-\d""")

    // ========================== Pages =====================================

    private val pageContainerSelector = ".spice-block-img-gallery, .wp-block-gallery, .spnc-entry-content, .leitor-cascata"

    override fun pageListParse(response: Response): List<Page> {
        val images = response.asJsoup().selectFirst(pageContainerSelector)?.select("img").orEmpty()
        if (images.isEmpty()) {
            throw Exception("Nenhuma imagem encontrada. Capítulos de novel (texto) não são suportados.")
        }
        return images.mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }
    }

    override fun imageRequest(page: Page): Request {
        // Some old chapters were saved with temporary addresses that never worked for readers
        if (page.imageUrl!!.startsWith("blob:")) {
            throw Exception("Esta imagem está quebrada no próprio site")
        }
        return super.imageRequest(page)
    }

    override fun imageUrlParse(response: Response): String = ""

    // =========================== Filters ==================================

    private class BoxList(title: String, values: List<BoxValue>) : Filter.Group<CheckBox>(title, values.map { CheckBox(it.name, it.id) })

    private class CheckBox(name: String, val id: String = name) : Filter.CheckBox(name)

    private class BoxValue(val name: String, val id: String = name)

    private var options: List<Pair<String, List<BoxValue>>> = emptyList()

    private val scope = CoroutineScope(Dispatchers.IO)

    private var fetchFiltersAttempts: Int = 0

    private fun fetchFilters() {
        if (fetchFiltersAttempts < 3 && options.isEmpty()) {
            try {
                options = client.newCall(filterRequest()).execute()
                    .use { parseOptions(it.asJsoup()) }
            } catch (_: Exception) {
            } finally {
                fetchFiltersAttempts++
            }
        }
    }

    private fun filterRequest(): Request = GET("$baseUrl/pesquisar", headers)

    private fun parseOptions(document: Document): List<Pair<String, List<BoxValue>>> {
        val filtersSelectors = setOf(
            "grp-alfabeto",
            "grp-demografia",
            "grp-classificacao",
            "grp-categorias",
            "grp-tags",
        )
        return filtersSelectors.mapNotNull { selector ->
            val title = document.selectFirst(".filter-section-title:has( + #$selector)")?.text()
                ?: return@mapNotNull null
            title to document.select("#$selector .axn-chip").map { element ->
                BoxValue(element.text(), element.attr("data-value"))
            }
        }
    }

    override fun getFilterList(): FilterList {
        scope.launch { fetchFilters() }

        val filters: MutableList<Filter<out Any>> = mutableListOf()

        if (options.isNotEmpty()) {
            options.forEachIndexed { index, (title, values) ->
                if (index != 0) {
                    filters += Filter.Separator()
                }
                filters += BoxList(title, values)
            }
        } else {
            filters += listOf(
                Filter.Separator(),
                Filter.Header("Aperte 'Redefinir' para tentar mostrar os filtros"),
            )
        }
        return FilterList(filters)
    }

    // =========================== Utils ====================================

    private fun checkResponse(response: Response) {
        if (!response.isSuccessful) {
            response.close()
            throw Exception("O site respondeu com o erro HTTP ${response.code}")
        }
    }

    private fun mangaFromElement(element: Element): SManga = SManga.create().apply {
        title = element.selectFirst("h2, h3, .search-content")!!.text()
        thumbnail_url = element.selectFirst("img")?.absUrl("src")
        setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
    }
}
