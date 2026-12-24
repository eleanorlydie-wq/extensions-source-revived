package eu.kanade.tachiyomi.multisrc.keyoapp

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Sites on the Livewire based version of Keyoapp: `/search` and `/latest` are paginated on the
 * server, and chapters are read at `/read/<id>`.
 */
abstract class KeyoappLivewire(
    name: String,
    baseUrl: String,
    lang: String,
) : Keyoapp(name, baseUrl, lang) {

    // ============================== Popular ==============================

    // The home page only has a short fixed list
    override fun popularMangaRequest(page: Int): Request = GET("$baseUrl/search?sort=popular&page=$page", headers)

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ============================== Latest ===============================

    override fun latestUpdatesRequest(page: Int): Request = GET("$baseUrl/latest?page=$page", headers)

    // Only the link to the next page is rendered
    override fun latestUpdatesNextPageSelector(): String? = "a[href*='?page=']"

    // ============================== Search ===============================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/search".toHttpUrl().newBuilder().apply {
            if (page > 1) addQueryParameter("page", page.toString())
            // Longer titles are answered with a 404
            if (query.isNotBlank()) addQueryParameter("title", query.trim().take(100))
            filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
        }.build()
        return GET(url, headers)
    }

    override fun searchMangaSelector() = "main#main-content [wire:key*='serie']"

    override fun searchMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        // Every search page has the filters
        if (filterGroups.isEmpty()) filterGroups = parseFilterGroups(document)
        val entries = document.select(searchMangaSelector())
        val mangas = entries.filterNot { it.isBlocked() }.map(::searchMangaFromElement)
        return MangasPage(mangas, hasNextPage = entries.size >= 20)
    }

    // ============================== Filters ==============================

    private var filterGroups: List<FilterGroup> = emptyList()

    override fun getFilterList(): FilterList {
        if (filterGroups.isEmpty()) return super.getFilterList()
        return FilterList(filterGroups.map(::SelectFilter))
    }

    // Only the latest list needs this request
    override fun fetchGenres() {
        if (filterGroups.isNotEmpty()) return
        filterGroups = client.newCall(genresRequest()).execute().use { parseFilterGroups(it.asJsoup()) }
    }

    override fun genresRequest() = GET("$baseUrl/search", headers)

    // The website takes one value per filter
    private fun parseFilterGroups(document: Document): List<FilterGroup> = document
        .select("select[wire:model.live]")
        .map { select ->
            FilterGroup(
                name = select.attr("aria-label"),
                param = select.attr("wire:model.live"),
                options = select.select("option").map { it.text() to it.attr("value") },
            )
        }

    // ============================== Details ==============================

    override val descriptionSelector = "#expand_content"
    override val statusSelector = "a[aria-label=Status]"
    override val typeSelector = "a[aria-label=Type]"
    override val authorSelector = "dt:contains(Author) + dd"
    override val artistSelector = "dt:contains(Artist) + dd"
    override val genreSelector = "div:has(>h1) a[href*='/genres/']"

    // ============================= Chapters ==============================

    override val paidChapterSelector = "img[alt~=Coin], img[src*=star-circle]"

    override fun chapterListSelector(): String {
        val chapters = "#chapters > div:not(:has(.text-sm span:matches(Upcoming)))"
        return if (preferences.showPaidChapters) chapters else "$chapters:not(:has($paidChapterSelector))"
    }

    // =============================== Pages ===============================

    override fun pageListParse(document: Document): List<Page> {
        val pages = document.selectFirst("[x-data^=immersiveReader]")?.attr("x-data")
            ?.substringAfter("JSON.parse('", "")
            ?.substringBefore("')")
            ?.ifEmpty { null }
            ?: throw Exception("No pages found. If the chapter is paid, buy it on the website and log in via WebView")

        // The list is an escaped JavaScript string: the first pass removes the escapes
        return "\"$pages\"".parseAs<String>().parseAs<List<PageDto>>()
            .mapIndexed { index, page -> Page(index, imageUrl = page.path) }
    }

    // ============================= Utilities =============================

    // Covers are plain <img> tags
    override fun Element.getImageUrl(selector: String): String? = selectFirst("img[alt$=' cover']")?.attr("abs:src")
}

@Serializable
private class PageDto(
    val path: String,
)
