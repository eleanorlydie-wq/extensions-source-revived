package eu.kanade.tachiyomi.extension.id.mgkomik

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale

class MGKomik : HttpSource() {

    override val name = "MG Komik"

    override val baseUrl = "https://one.mgkomik.to"

    override val lang = "id"

    override val supportsLatest = true

    override val client = network.client.newBuilder()
        .rateLimit(2)
        .build()

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.ROOT)

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // ================================== Popular ======================================

    override fun popularMangaRequest(page: Int): Request = browseRequest(page, "trending")

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ================================== Latest =======================================

    override fun latestUpdatesRequest(page: Int): Request = browseRequest(page, "latest")

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // ================================== Search =======================================

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (!query.startsWith("https://")) return super.fetchSearchManga(page, query, filters)

        val url = query.toHttpUrl()
        val slug = url.pathSegments.getOrNull(1).orEmpty()
        if (url.host !in SITE_HOSTS || url.pathSegments[0] != "komik" || slug.isEmpty()) {
            throw Exception("Unsupported url")
        }

        val manga = SManga.create().apply { this.url = "/komik/$slug/" }
        return client.newCall(mangaDetailsRequest(manga))
            .asObservableSuccess()
            .map { response ->
                val details = mangaDetailsParse(response).apply {
                    this.url = manga.url
                    initialized = true
                }
                MangasPage(listOf(details), false)
            }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = browseUrl(page).apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())

            filters.forEach { filter ->
                when (filter) {
                    is SelectFilter -> if (filter.value.isNotEmpty()) addQueryParameter(filter.param, filter.value)

                    is TypeFilter ->
                        filter.state
                            .filter { it.state }
                            .forEach { addQueryParameter("types[]", it.value) }

                    is GenreFilter -> filter.state.forEach {
                        when (it.state) {
                            Filter.TriState.STATE_INCLUDE -> addQueryParameter("genres[]", it.value)
                            Filter.TriState.STATE_EXCLUDE -> addQueryParameter("exclude[]", it.value)
                        }
                    }

                    else -> {}
                }
            }
        }.build()

        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val result = response.parseAs<BrowseDto>()
        val mangas = Jsoup.parseBodyFragment(result.html, baseUrl)
            .select("article.card")
            .map(::mangaFromElement)

        return MangasPage(mangas, result.page < result.pages)
    }

    private fun browseUrl(page: Int) = "$baseUrl/api/browse".toHttpUrl().newBuilder()
        .addQueryParameter("page", page.toString())

    private fun browseRequest(page: Int, order: String): Request {
        val url = browseUrl(page)
            .addQueryParameter("order", order)
            .build()

        return GET(url, headers)
    }

    private fun mangaFromElement(element: Element) = SManga.create().apply {
        title = element.selectFirst(".card-title")!!.text()
        element.selectFirst("a.card-cover")!!.let {
            setUrlWithoutDomain(it.absUrl("href"))
            thumbnail_url = it.selectFirst("> img")?.absUrl("src")
        }
    }

    // ================================== Details ======================================

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()

        return SManga.create().apply {
            title = document.selectFirst("h1.d-title")!!.text()
            thumbnail_url = document.selectFirst("#dCover")?.absUrl("src")
            author = document.infoText("Author")
            artist = document.infoText("Artist")
            genre = document.select(".d-genres a.chip").joinToString { it.text() }
            status = when (document.selectFirst(".d-badges [class*=st-txt-]")?.text()?.lowercase(Locale.ROOT)) {
                "ongoing" -> SManga.ONGOING
                "completed" -> SManga.COMPLETED
                "hiatus" -> SManga.ON_HIATUS
                else -> SManga.UNKNOWN
            }
            description = buildString {
                append(document.select(".info-syn .syn-body p").joinToString("\n\n") { it.text() })

                val altNames = document.select(".info-alts li").eachText()
                if (altNames.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append("Nama alternatif:\n")
                    altNames.joinTo(this, "\n") { "- $it" }
                }
            }
        }
    }

    private fun Document.infoText(label: String): String? = select("dl.info-table > div")
        .firstOrNull { it.selectFirst("dt")?.text() == label }
        ?.selectFirst("dd")
        ?.text()

    // ================================== Chapters =====================================

    override fun chapterListParse(response: Response): List<SChapter> = response.asJsoup()
        .select("#chList > li")
        .map { element ->
            SChapter.create().apply {
                val link = element.selectFirst("a")!!
                // Libraries hold full addresses on the old domain, a new form would list every chapter as new
                url = SAVED_CHAPTER_HOST + link.absUrl("href").toHttpUrl().encodedPath
                name = element.selectFirst(".ch-name")!!.text()
                date_upload = dateFormat.tryParse(element.selectFirst("time")?.attr("datetime"))
            }
        }

    // =================================== Pages =======================================

    override fun pageListRequest(chapter: SChapter): Request {
        val path = chapter.url.toHttpUrlOrNull()?.encodedPath ?: chapter.url
        return GET(baseUrl + path, headers)
    }

    override fun pageListParse(response: Response): List<Page> = response.asJsoup()
        .select("figure.rd-page img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // ================================== Filters ======================================

    override fun getFilterList() = FilterList(
        OrderFilter(),
        StatusFilter(),
        TypeFilter(),
        GenreModeFilter(),
        GenreFilter(),
    )

    companion object {
        private const val SAVED_CHAPTER_HOST = "https://id.mgkomik.cc"
        private val SITE_HOSTS = setOf("one.mgkomik.to", "id.mgkomik.cc")
    }
}
