package eu.kanade.tachiyomi.multisrc.keyoapp

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Sites on the second version of Keyoapp: series are at `/<slug>`, chapters at
 * `/<slug>-chapter-<number>`, and the lists come from `?_ajax=` requests.
 *
 * The entries keep the addresses of the first version, `/series/<slug or uid>/` and
 * `/chapter/<series uid>-<chapter uid>/`. The sites redirect both, so libraries stay valid.
 */
abstract class KeyoappV2(
    name: String,
    baseUrl: String,
    lang: String,
) : Keyoapp(name, baseUrl, lang) {

    private val xhrHeaders: Headers by lazy {
        headersBuilder().set("X-Requested-With", "XMLHttpRequest").build()
    }

    // ============================== Popular ==============================

    override fun popularMangaRequest(page: Int): Request = listRequest(page) {
        addQueryParameter("sort", "popular")
    }

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ============================== Latest ===============================

    override fun latestUpdatesRequest(page: Int): Request {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("_ajax", "recent-chapters")
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url, xhrHeaders)
    }

    override fun latestUpdatesSelector() = "article.ru-card"

    override fun latestUpdatesFromElement(element: Element): SManga = SManga.create().apply {
        val link = element.selectFirst(".ru-title > a")!!
        url = link.seriesUrl()
        title = link.text()
        thumbnail_url = element.selectFirst("img.ru-cover-img")?.attr("abs:data-src")?.toCoverUrl()
    }

    override fun latestUpdatesNextPageSelector(): String? = "button[aria-label^=Next]:not([disabled])"

    // ============================== Search ===============================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = listRequest(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
    }

    private fun listRequest(page: Int, block: HttpUrl.Builder.() -> Unit): Request {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("_ajax", "search")
            .addQueryParameter("offset", ((page - 1) * PAGE_SIZE).toString())
            .apply(block)
            .build()
        return GET(url, xhrHeaders)
    }

    override fun searchMangaSelector() = "a.group[href]:not([data-type=novel])"

    override fun searchMangaFromElement(element: Element): SManga = SManga.create().apply {
        url = element.seriesUrl()
        title = element.selectFirst("h2")!!.text()
        thumbnail_url = element.selectFirst("img")?.attr("abs:data-src")?.toCoverUrl()
    }

    override fun searchMangaParse(response: Response): MangasPage {
        launchFetchGenres()
        val data = response.parseAs<SearchDto>()
        val mangas = Jsoup.parseBodyFragment(data.html, baseUrl)
            .select(searchMangaSelector())
            .filterNot { it.isBlocked() }
            .map(::searchMangaFromElement)
        return MangasPage(mangas, data.hasMore)
    }

    // "/<slug>" to "/series/<slug>/"
    private fun Element.seriesUrl(): String = "/series/${attr("href").trim('/')}/"

    // The image proxy sends the original, up to several MB, unless a width is given
    private fun String.toCoverUrl(): String? = toHttpUrlOrNull()?.newBuilder()
        ?.setQueryParameter("w", "480")
        ?.build()
        ?.toString()

    // ============================== Filters ==============================

    private var filterGroups: List<FilterGroup> = emptyList()

    private var filterAttempts = 0

    override fun getFilterList(): FilterList {
        if (filterGroups.isEmpty()) return super.getFilterList()
        return FilterList(
            filterGroups.map {
                if (it.param.endsWith("[]")) MultiSelectFilter(it) else SelectFilter(it)
            },
        )
    }

    override fun fetchGenres() {
        if (filterGroups.isNotEmpty() || filterAttempts >= 3) return
        filterAttempts++
        filterGroups = client.newCall(genresRequest()).execute().use { parseFilterGroups(it.asJsoup()) }
    }

    override fun genresRequest(): Request = GET("$baseUrl/?browse=1", headers)

    private fun parseFilterGroups(document: Document): List<FilterGroup> = document
        .select("[id^=fsel-]:has(a[role=option])")
        .mapNotNull { group ->
            val options = group.select("a[role=option][href]").map { it.text() to it.attr("abs:href").toHttpUrl() }
            val param = options.firstNotNullOfOrNull { (_, url) -> url.queryParameterNames.firstOrNull { it != "browse" } }
                ?: return@mapNotNull null
            FilterGroup(
                name = document.selectFirst("#${group.id()}-label")?.text() ?: param,
                param = param,
                // The default option has no parameter
                options = options.map { (name, url) -> name to url.queryParameter(param).orEmpty() }
                    .filter { it.second != "novel" },
            )
        }

    // ============================== Details ==============================

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.url.trim('/').substringAfterLast('/')}"

    override fun mangaDetailsRequest(manga: SManga): Request = GET(getMangaUrl(manga), headers)

    override fun mangaDetailsParse(document: Document): SManga = SManga.create().apply {
        document.seriesElement()
        // Layout without labels: "By Author, Artist"
        val credits = document.selectFirst("p.l2-by")?.text()?.removePrefix("By ")?.split(", ").orEmpty()

        title = document.selectFirst("h1")!!.text()
        thumbnail_url = document.selectFirst("meta[property=og:image]")?.attr("content")?.toCoverUrl()
        description = document.selectFirst("#series-desc")?.wholeText()?.trim()
        author = document.credit("Author") ?: credits.firstOrNull()
        artist = document.credit("Artist") ?: credits.drop(1).joinToString().ifEmpty { null }
        status = document.selectFirst(STATUS_SELECTOR).parseStatus()
        genre = buildList {
            document.selectFirst(TYPE_SELECTOR)?.text()?.lowercase()?.replaceFirstChar(Char::titlecase)?.let(::add)
            addAll(document.select("a[href*='?browse&tag']").eachText())
        }.distinct().joinToString()
    }

    private fun Document.credit(label: String): String? = (
        selectFirst("span.text-xs:containsOwn($label)")?.parent()?.nextElementSibling()
            ?: selectFirst(".l3-person:has(.l3-role:containsOwn($label)) .truncate")
        )?.text()?.ifEmpty { null }

    private fun Document.seriesElement(): Element = selectFirst("[data-series-uid][data-series-slug]")
        ?: throw Exception("Series not found on the website")

    // ============================= Chapters ==============================

    override fun chapterListRequest(manga: SManga): Request = mangaDetailsRequest(manga)

    override fun chapterListSelector(): String {
        val chapters = "a.chapter-row[data-ch-uid]"
        return if (preferences.showPaidChapters) chapters else "$chapters:not([data-ch-locked=1])"
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        checkSeries(mangaDetailsParse(document))
        val series = document.seriesElement()
        val seriesUid = series.attr("data-series-uid")
        val url = baseUrl.toHttpUrl().newBuilder()
            .addQueryParameter("_chapters_html", "1")
            .addQueryParameter("series_slug", series.attr("data-series-slug"))
            .build()
        val data = client.newCall(GET(url, xhrHeaders)).execute().parseAs<ChaptersDto>()

        return Jsoup.parseBodyFragment(data.rowsHtml, baseUrl).select(chapterListSelector()).map { row ->
            chapterFromElement(row).apply { this.url = "/chapter/$seriesUid-${row.attr("data-ch-uid")}/" }
        }
    }

    override fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        val label = element.attr("data-ch-label")
        name = if (element.attr("data-ch-locked") == "1") "🔒 $label" else label
        date_upload = element.attr("data-ch-date").toLongOrNull()?.times(1000) ?: 0L
    }

    // =============================== Pages ===============================

    override fun pageListParse(document: Document): List<Page> {
        val images = document.select("#strip-reader img.reader-page")
        if (images.isEmpty()) {
            throw Exception("No pages found. If the chapter is paid, buy it on the website and log in via WebView")
        }
        return images.mapIndexed { index, img -> Page(index, imageUrl = img.attr("abs:src")) }
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val STATUS_SELECTOR = ":matchesOwn((?i)^(ongoing|completed|dropped|paused|hiatus)(\\s+series)?$)"
        private const val TYPE_SELECTOR = ":matchesOwn((?i)^(manhwa|manhua|manga|mangatoon)$)"
    }
}

@Serializable
private class SearchDto(
    val html: String,
    @SerialName("has_more") val hasMore: Boolean,
)

@Serializable
private class ChaptersDto(
    @SerialName("rows_html") val rowsHtml: String,
)
