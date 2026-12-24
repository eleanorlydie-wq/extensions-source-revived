package eu.kanade.tachiyomi.extension.pt.fenixproject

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
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class FenixProject : HttpSource() {

    override val name = "Fenix Project"

    override val baseUrl = "https://fenixproject.website"

    override val lang = "pt-BR"

    override val supportsLatest = true

    override val client = network.client.newBuilder()
        .rateLimit(3)
        .build()

    private val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("America/Sao_Paulo")
    }

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // ============================== Popular ===============================
    override fun popularMangaRequest(page: Int) = listRequest(page, "mais-vistos")

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("#works-grid > div").map(::mangaFromElement)

        return MangasPage(mangas, document.selectFirst("a[rel=next]") != null)
    }

    private fun mangaFromElement(element: Element) = SManga.create().apply {
        // The site dropped the slash at the end, libraries still have it
        url = element.selectFirst("a[href^=/manga/]")!!.attr("href").trimEnd('/') + "/"
        title = element.selectFirst("h3")!!.text()
        thumbnail_url = element.selectFirst("img")?.absUrl("src")
    }

    private fun listRequest(page: Int, order: String): Request {
        val url = listUrl("manhwas", page)
            .addQueryParameter("ordem", order)
            .build()

        return GET(url, headers)
    }

    private fun listUrl(path: String, page: Int): HttpUrl.Builder = "$baseUrl/$path".toHttpUrl().newBuilder()
        .addQueryParameter("pagina", page.toString())

    // =============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int) = listRequest(page, "recentes")

    override fun latestUpdatesParse(response: Response) = popularMangaParse(response)

    // =============================== Search ===============================
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (!query.startsWith("https://")) return super.fetchSearchManga(page, query, filters)

        val url = query.toHttpUrl()
        val slug = url.pathSegments.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga" || slug.isNullOrEmpty()) {
            throw Exception("Link não suportado")
        }

        val entry = SManga.create().apply { this.url = "/manga/$slug/" }
        return fetchMangaDetails(entry).map { manga ->
            MangasPage(listOf(manga.apply { this.url = entry.url }), false)
        }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = if (query.isNotBlank()) {
            listUrl("pesquisar", page)
                .addQueryParameter("q", query.trim())
                .build()
        } else {
            listUrl("manhwas", page).apply {
                filters.filterIsInstance<SelectFilter>()
                    .filter { it.value.isNotEmpty() }
                    .forEach { addQueryParameter(it.param, it.value) }
            }.build()
        }

        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response) = popularMangaParse(response)

    override fun getFilterList() = FilterList(
        Filter.Header("Os filtros são ignorados ao buscar por texto"),
        SortFilter(),
        GenreFilter(),
    )

    // =============================== Details ==============================
    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        val info = document.select("dl dt").associate { it.text() to it.nextElementSibling()?.text() }

        return SManga.create().apply {
            title = document.selectFirst("main h1")!!.text()
            thumbnail_url = document.selectFirst("main img[alt]:not([alt=''])")?.absUrl("src")
            author = info["Autor"]?.takeIf { it != "—" }
            artist = info["Artista"]?.takeIf { it != "—" }
            genre = document.select("a[href*='genero=']").joinToString { it.text() }
            description = document.selectFirst("h2:matchesOwn(^\\s*Sinopse\\s*$) + *")?.wholeText()?.trim()
            status = info["Status"].orEmpty().lowercase().let {
                when {
                    "andamento" in it -> SManga.ONGOING
                    "conclu" in it -> SManga.COMPLETED
                    "hiato" in it -> SManga.ON_HIATUS
                    "cancel" in it -> SManga.CANCELLED
                    else -> SManga.UNKNOWN
                }
            }
        }
    }

    // ============================== Chapters ==============================
    override fun chapterListParse(response: Response): List<SChapter> {
        val latest = response.asJsoup().select("div[id^=chapter-card-]").map { element ->
            SChapter.create().apply {
                url = element.selectFirst("a")!!.chapterUrl()
                name = element.selectFirst("span[title]")!!.text()
                date_upload = dateFormat.tryParse(element.select("span").eachText().firstOrNull(DATE_REGEX::matches))
            }
        }
        if (latest.size < DETAILS_CHAPTER_LIMIT) return latest

        // The details page only has the latest chapters, the reader's menu has all of them but without dates
        val dates = latest.associate { it.url to it.date_upload }
        return client.newCall(pageListRequest(latest.first())).execute().use { reader ->
            if (!reader.isSuccessful) throw Exception("HTTP error ${reader.code}")

            reader.asJsoup().select("#chapter-select-top a").map { element ->
                SChapter.create().apply {
                    url = element.chapterUrl()
                    name = element.text()
                    date_upload = dates[url] ?: 0L
                }
            }
        }
    }

    // Libraries hold full chapter addresses with a slash at the end, a new form would list every chapter as new
    private fun Element.chapterUrl() = absUrl("href").trimEnd('/') + "/"

    // =============================== Pages ================================
    // Chapters saved by older versions can be on a former domain, which belongs to an unrelated site now
    override fun pageListRequest(chapter: SChapter) = GET(baseUrl + chapter.url.replaceFirst(HOST_REGEX, ""), headers)

    override fun pageListParse(response: Response): List<Page> = response.asJsoup()
        .select("img[alt^='Página ']")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    companion object {
        private const val DETAILS_CHAPTER_LIMIT = 10
        private val DATE_REGEX = Regex("""\d{2}/\d{2}/\d{4}""")
        private val HOST_REGEX = Regex("^https?://[^/]+")
    }
}
