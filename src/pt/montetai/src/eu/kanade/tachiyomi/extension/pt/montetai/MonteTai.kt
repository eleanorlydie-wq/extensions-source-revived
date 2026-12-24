package eu.kanade.tachiyomi.extension.pt.montetai

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

class MonteTai :
    Madara(
        "Monte Tai",
        "https://montetaiscanlator.xyz",
        "pt-BR",
        SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")),
    ) {
    override val client = super.client.newBuilder()
        .rateLimit(3, 1.seconds)
        .build()

    // The site moved its titles from /manga/ to /obra/. Entries keep the old address so that
    // libraries and reading history stay valid.
    private fun String.toStoredUrl() = replaceFirst("/obra/", "/manga/")

    private fun String.toSiteUrl() = replaceFirst("/manga/", "/obra/")

    // ============================== Popular ===============================
    override fun popularMangaRequest(page: Int) = GET(catalogUrl(page).addQueryParameter("mt_sort", "views").build(), headers)

    override fun popularMangaSelector() = "article.mtv-card"

    override fun popularMangaFromElement(element: Element) = SManga.create().apply {
        setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href").toStoredUrl())
        title = element.selectFirst("h3")!!.text()
        thumbnail_url = element.selectFirst("img")?.let(::imageFromElement)
    }

    override fun popularMangaNextPageSelector(): String? = ".mtv-pagination span + a"

    // =============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int) = GET(catalogUrl(page).addQueryParameter("mt_sort", "latest").build(), headers)

    // =============================== Search ===============================
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = catalogUrl(page)

        if (query.isNotBlank()) {
            url.addQueryParameter("s", query.trim())
        }

        filters.filterIsInstance<CatalogFilter>().forEach { filter ->
            filter.toUriPart().takeIf(String::isNotEmpty)?.let { url.addQueryParameter(filter.param, it) }
        }

        return GET(url.build(), headers)
    }

    override fun searchMangaSelector() = popularMangaSelector()

    override fun searchMangaFromElement(element: Element) = popularMangaFromElement(element)

    private fun catalogUrl(page: Int): HttpUrl.Builder = "$baseUrl/obras/".toHttpUrl().newBuilder()
        .addQueryParameter("mt_page", page.toString())

    // =============================== Filters ==============================
    private class CatalogFilter(title: String, val param: String, options: List<Pair<String, String>>) : UriPartFilter(title, options.toTypedArray())

    override fun getFilterList(): FilterList {
        launchIO { fetchGenres() }

        val filters = mutableListOf<Filter<*>>(
            CatalogFilter("Ordenar por", "mt_sort", sortOptions),
            CatalogFilter("Status", "mt_status", statusOptions),
            CatalogFilter("Formato", "mt_type", typeOptions),
        )

        filters += if (genresList.isNotEmpty()) {
            CatalogFilter("Gênero", "mt_genre", listOf("Todos" to "") + genresList.map { it.name to it.id })
        } else {
            Filter.Header(intl["genre_missing_warning"])
        }

        return FilterList(filters)
    }

    private val sortOptions = listOf(
        "Últimas atualizações" to "latest",
        "Adicionadas recentemente" to "new-manga",
        "Nome: A–Z" to "alphabet",
        "Mais vistas" to "views",
        "Em alta na semana" to "trending",
        "Melhor avaliadas" to "rating",
    )

    private val statusOptions = listOf(
        "Todos" to "",
        "Em andamento" to "on-going",
        "Concluída" to "end",
        "Cancelada" to "canceled",
        "Em pausa" to "on-hold",
        "Hiato" to "hiatus",
    )

    private val typeOptions = listOf(
        "Todos" to "",
        "Mangá" to "manga",
        "Manhwa" to "manhwa",
        "Manhua" to "manhua",
        "Webtoon" to "webtoon",
    )

    override fun genresRequest() = GET("$baseUrl/obras/", headers)

    override fun parseGenres(document: Document) = document.select("select[name=mt_genre] option")
        .filter { it.attr("value").isNotEmpty() }
        .map { Genre(it.text(), it.attr("value")) }

    // =============================== Details ==============================
    override fun getMangaUrl(manga: SManga) = baseUrl + manga.url.toSiteUrl()

    override fun mangaDetailsRequest(manga: SManga) = GET(getMangaUrl(manga), headers)

    override val mangaDetailsSelectorTitle = "#mtv-work-title"
    override val mangaDetailsSelectorThumbnail = "img.mtv-work-cover"
    override val mangaDetailsSelectorDescription = ".mtv-work-synopsis-copy"

    override fun mangaDetailsParse(document: Document) = super.mangaDetailsParse(document).apply {
        status = when (document.selectFirst(".mtv-work-copy .mtv-status")?.text()?.lowercase()) {
            "em andamento" -> SManga.ONGOING
            "concluída" -> SManga.COMPLETED
            "cancelada" -> SManga.CANCELLED
            "em pausa", "hiato" -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
    }

    // ============================== Chapters ==============================
    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        var document = response.asJsoup()
        val chapters = mutableListOf<SChapter>()
        val knownUrls = hashSetOf<String>()

        while (true) {
            // A page without new chapters means that the site repeats itself
            val newChapters = document.select(chapterListSelector()).map(::chapterFromElement).filter { knownUrls.add(it.url) }
            if (newChapters.isEmpty()) break
            chapters += newChapters

            val nextPage = document.selectFirst(".mtv-pagination span + a[href*=mt_chapter_page]") ?: break
            document = client.newCall(GET(nextPage.absUrl("href"), headers)).execute().use {
                if (!it.isSuccessful) throw Exception("HTTP ${it.code}")
                it.asJsoup()
            }
        }

        return chapters
    }

    override fun chapterListSelector() = "a.mtv-chapter"

    override fun chapterFromElement(element: Element) = SChapter.create().apply {
        url = element.absUrl("href").toStoredUrl()
        name = element.selectFirst(".mtv-chapter-title")!!.ownText()
        date_upload = parseChapterDate(element.selectFirst("time")?.text())
    }

    // =============================== Pages ================================
    override fun pageListRequest(chapter: SChapter): Request {
        val url = chapter.url.toSiteUrl()
        return GET(if (url.startsWith("http")) url else baseUrl + url, headers)
    }

    override val pageListParseSelector = ".mtv-reader-pages img"
}
