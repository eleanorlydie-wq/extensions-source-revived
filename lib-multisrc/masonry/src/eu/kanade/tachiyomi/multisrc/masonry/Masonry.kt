package eu.kanade.tachiyomi.multisrc.masonry

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import rx.Observable

abstract class Masonry(
    override val name: String,
    override val baseUrl: String,
    override val lang: String,
) : HttpSource() {

    override val supportsLatest = true

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    override fun popularMangaRequest(page: Int): Request = gridRequest(page, "updates", "trending")

    private fun gridRequest(page: Int, content: String, sort: String): Request {
        val url = "$baseUrl/gridapi/".toHttpUrl().newBuilder()
            .addQueryParameter("content", content)
            .addQueryParameter("sort", sort)
            .addQueryParameter("mpage", page.toString())
            .build()
        return GET(url, headers)
    }

    override fun popularMangaParse(response: Response): MangasPage {
        scope.launch { getTags() }
        val figures = response.asJsoup().select("figure")
        return MangasPage(figures.mapNotNull(::mangaFromElement), figures.size >= GRID_PAGE_SIZE)
    }

    private fun mangaFromElement(element: Element): SManga? {
        // Videos are listed between the galleries
        if (element.selectFirst(".icon-play, video, a[href*=/video/]") != null) return null
        val link = element.selectFirst("a") ?: return null
        return SManga.create().apply {
            setUrlWithoutDomain(link.absUrl("href"))
            // Some galleries have no title, the card then only names the models
            title = link.attr("title")
                .ifEmpty { element.select("a[href*=/model/]").eachText().joinToString() }
                .ifEmpty { return null }
            thumbnail_url = element.selectFirst("img")?.imgAttr()
        }
    }

    override fun latestUpdatesRequest(page: Int): Request = gridRequest(page, "updates", "newest")

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        if (query.isNotEmpty()) {
            val url = "$baseUrl/search/post/".toHttpUrl().newBuilder()
                .addPathSegment(query.trim())
                .addEncodedPathSegments("mpage/$page/")
                .build()
            return GET(url, headers)
        }

        val content = buildJsonObject {
            put("content", "pix")
            put("quality", "0")
            put("label", filters.firstInstanceOrNull<TagFilter>()?.selected.orEmpty().ifEmpty { "0" })
            put("ord", filters.firstInstanceOrNull<SortFilter>()?.selected ?: "popular")
        }
        return gridRequest(page, content.toString(), "filter")
    }

    override fun searchMangaParse(response: Response): MangasPage {
        if (response.request.url.pathSegments.first() == "gridapi") {
            return popularMangaParse(response)
        }

        val document = response.asJsoup()
        val mangas = document.select(".list-gallery:not(.static) figure").mapNotNull(::mangaFromElement)
        val hasNextPage = document.selectFirst(".pagination-a li.next") != null
        return MangasPage(mangas, hasNextPage)
    }

    private var tags = emptyList<Pair<String, String>>()
    private var tagsFetchAttempt = 0
    private val scope = CoroutineScope(Dispatchers.IO)

    @Synchronized
    private fun getTags() {
        if (tags.isEmpty() && tagsFetchAttempt < 3) {
            runCatching {
                tags = client.newCall(GET("$baseUrl/sort/newest/", headers))
                    .execute().asJsoup()
                    .select("#filter-a section[data-slot=tags] label")
                    .mapNotNull {
                        Pair(
                            it.select(".txt").text(),
                            it.select("input").attr("value"),
                        )
                    }
                    .takeIf { it.isNotEmpty() }
                    ?.let { listOf(Pair("", "")) + it }
                    .orEmpty()
            }
            tagsFetchAttempt++
        }
    }

    override fun getFilterList(): FilterList {
        val filters = mutableListOf(
            Filter.Header("Filters ignored with text search"),
            Filter.Separator(),
            SortFilter(),
        )

        if (tags.isEmpty()) {
            filters.add(
                Filter.Header("Press 'reset' to attempt to load tags"),
            )
        } else {
            filters.add(
                TagFilter(tags),
            )
        }

        return FilterList(filters)
    }

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            document.selectFirst("p.link-btn")?.run {
                artist = select("a[href*=/model/]").eachText().joinToString()
                genre = select("a[href*=/tag/]").eachText().joinToString()
                author = selectFirst("a")?.text()
            }
            description = document.selectFirst("#content > p")?.text()
            status = SManga.COMPLETED
            update_strategy = UpdateStrategy.ONLY_FETCH_ONCE
        }
    }

    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = Observable.just(
        listOf(
            SChapter.create().apply {
                name = "Gallery"
                url = manga.url
            },
        ),
    )

    override fun chapterListParse(response: Response): List<SChapter> = throw UnsupportedOperationException()

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        return document.select(".list-gallery a[href^=https://cdn.]").mapIndexed { idx, img ->
            Page(idx, imageUrl = img.absUrl("href"))
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    protected fun Element.imgAttr(): String? = when {
        hasAttr("srcset") -> attr("abs:srcset").substringBefore(" ")
        hasAttr("data-cfsrc") -> attr("abs:data-cfsrc")
        hasAttr("data-src") -> attr("abs:data-src")
        hasAttr("data-lazy-src") -> attr("abs:data-lazy-src")
        else -> attr("abs:src")
    }

    companion object {
        private const val GRID_PAGE_SIZE = 20
    }
}
