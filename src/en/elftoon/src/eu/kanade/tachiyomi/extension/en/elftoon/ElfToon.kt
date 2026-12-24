package eu.kanade.tachiyomi.extension.en.elftoon

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.rateLimit
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import rx.Observable

class ElfToon : HttpSource() {

    override val name = "Elf Toon"

    override val baseUrl = "https://elftoon.net"

    override val lang = "en"

    override val supportsLatest = true

    override val client = network.client.newBuilder()
        .rateLimit(2)
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    private val rscHeaders by lazy {
        headersBuilder()
            .set("rsc", "1")
            .build()
    }

    // Popular
    override fun popularMangaRequest(page: Int): Request = seriesRequest(page, "", FilterList(SortFilter("popular")))

    override fun popularMangaParse(response: Response): MangasPage = seriesParse(response)

    // Latest
    override fun latestUpdatesRequest(page: Int): Request = seriesRequest(page, "", FilterList(SortFilter("updated")))

    override fun latestUpdatesParse(response: Response): MangasPage = seriesParse(response)

    // Search
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        val url = query.trim().takeIf { it.startsWith("https://") }?.toHttpUrlOrNull()
            ?: return super.fetchSearchManga(page, query, filters)

        val slug = url.takeIf { it.host == baseUrl.toHttpUrl().host }?.pathSegments?.let { path ->
            when {
                path[0] == "manga" -> path.getOrNull(1)
                path[0] == "series" && path.getOrNull(1) == "comic" -> path.getOrNull(2)
                else -> null
            }
        }
        if (slug.isNullOrEmpty()) throw Exception("Unsupported url")

        val manga = SManga.create().apply { this.url = "/manga/$slug/" }
        return fetchMangaDetails(manga).map {
            it.url = manga.url
            MangasPage(listOf(it), false)
        }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = seriesRequest(page, query, filters.ifEmpty { getFilterList() })

    override fun searchMangaParse(response: Response): MangasPage = seriesParse(response)

    private fun seriesRequest(page: Int, query: String, filters: List<*>): Request {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder().apply {
            addQueryParameter("contentMode", "comics")
            if (query.isNotBlank()) {
                addQueryParameter("q", query.trim())
            }
            filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
        }.build()

        return GET(url, headers)
    }

    private fun seriesParse(response: Response): MangasPage {
        val result = response.parseAs<SeriesListDto>()

        return MangasPage(result.data.map { it.toSManga(baseUrl) }, result.meta?.hasMore == true)
    }

    override fun getFilterList() = getFilters()

    // Details
    // Saved entries keep the address of the previous version of the site, /manga/<slug>/
    private val SManga.slug get() = url.trim('/').substringAfterLast('/')

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/comic/${manga.slug}"

    override fun mangaDetailsRequest(manga: SManga): Request {
        val url = getMangaUrl(manga).toHttpUrl().newBuilder()
            .addQueryParameter("sort", "desc")
            .addQueryParameter("_rsc", null) // the site redirects RSC requests without it
            .build()

        return GET(url, rscHeaders)
    }

    override fun mangaDetailsParse(response: Response): SManga = response.parseDetails().series.toSManga(baseUrl)

    private fun Response.parseDetails(): DetailsDto = extractNextJs<DetailsDto>(DetailsDto::matches)
        ?: throw Exception("Series not found, open it in WebView")

    // Chapters
    override fun chapterListRequest(manga: SManga): Request = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val firstPageUrl = response.request.url
        val details = response.parseDetails()

        val chapters = details.chapters.toMutableList()
        for (page in 2..(details.totalPages ?: 1)) {
            val url = firstPageUrl.newBuilder()
                .setQueryParameter("page", page.toString())
                .build()
            chapters += client.newCall(GET(url, rscHeaders)).execute().use { nextResponse ->
                if (!nextResponse.isSuccessful) throw Exception("HTTP error ${nextResponse.code}")
                nextResponse.parseDetails().chapters
            }
        }

        return chapters
            .filterNot { it.isLocked == true }
            .map { it.toSChapter(details.series.pathSlug) }
            .distinctBy { it.url }
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, number) = CHAPTER_URL_REGEX.find(chapter.url)?.destructured
            ?: throw Exception("Unknown chapter address, refresh the chapter list")

        return "$baseUrl/series/comic/$slug/chapter/${number.replace('-', '.')}"
    }

    // Pages
    override fun pageListRequest(chapter: SChapter): Request {
        val url = getChapterUrl(chapter).toHttpUrl().newBuilder()
            .addQueryParameter("_rsc", null)
            .build()

        return GET(url, rscHeaders)
    }

    override fun pageListParse(response: Response): List<Page> {
        val pages = response.extractNextJs<ChapterPagesDto>(ChapterPagesDto::matches)?.chapter?.pages.orEmpty()

        if (pages.isEmpty()) throw Exception("No pages found, the chapter may be locked")
        if (pages.any { it.isProtected }) throw Exception("This chapter uses protected images, read it in WebView")

        val base = baseUrl.toHttpUrl()
        return pages.mapIndexed { index, page ->
            Page(index, imageUrl = base.resolve(page.imageUrl!!)!!.toString())
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    companion object {
        // Saved chapters keep the address of the previous version of the site, /<slug>-chapter-10-5/
        private val CHAPTER_URL_REGEX = Regex("""^/(.+)-chapter-(\d+(?:-\d+)?)/?$""")
    }
}
