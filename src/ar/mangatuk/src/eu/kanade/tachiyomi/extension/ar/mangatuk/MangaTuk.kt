package eu.kanade.tachiyomi.extension.ar.mangatuk

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import rx.Observable

class MangaTuk : HttpSource() {

    override val name = "MangaTuk"

    override val baseUrl = "https://mangatuk.com"

    private val apiUrl = "https://api.mangatuk.com/api/catalog"

    override val lang = "ar"

    override val supportsLatest = true

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // Entries keep the addresses of the old site (/manga/<slug>/) so that libraries and reading
    // history stay valid. Only the slugs are used for requests.
    private val SManga.slug get() = url.trim('/').substringAfterLast('/')

    private val SChapter.slugs get() = url.substringBefore('?').trim('/').split('/').takeLast(2)

    // ============================== Popular ===============================
    override fun popularMangaRequest(page: Int) = listRequest(page, sort = "popular")

    override fun popularMangaParse(response: Response): MangasPage {
        val result = response.parseAs<SeriesListDto>()
        val offset = response.request.url.queryParameter("offset")!!.toInt()
        return MangasPage(result.data.map { it.toSManga() }, offset + PAGE_SIZE < result.total)
    }

    private fun listRequest(page: Int, sort: String, query: String = "", status: String = ""): Request {
        val url = "$apiUrl/search".toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            addQueryParameter("sort", sort)
            if (status.isNotEmpty()) addQueryParameter("status", status)
            addQueryParameter("limit", PAGE_SIZE.toString())
            addQueryParameter("offset", ((page - 1) * PAGE_SIZE).toString())
        }.build()
        return GET(url, headers)
    }

    // =============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int) = listRequest(page, sort = "latest_updates")

    override fun latestUpdatesParse(response: Response) = popularMangaParse(response)

    // =============================== Search ===============================
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        val url = query.trim().toHttpUrlOrNull() ?: return super.fetchSearchManga(page, query, filters)
        val slug = url.pathSegments.getOrNull(1)

        if (url.host != baseUrl.toHttpUrl().host || slug.isNullOrEmpty()) {
            throw Exception("رابط غير مدعوم")
        }

        return fetchMangaDetails(SManga.create().apply { this.url = "/manga/$slug/" })
            .map { MangasPage(listOf(it), false) }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList) = listRequest(
        page,
        sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: "popular",
        query = query.trim(),
        status = filters.firstInstanceOrNull<StatusFilter>()?.selected.orEmpty(),
    )

    override fun searchMangaParse(response: Response) = popularMangaParse(response)

    override fun getFilterList() = FilterList(
        SortFilter(),
        StatusFilter(),
    )

    // =============================== Details ==============================
    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.slug}"

    override fun mangaDetailsRequest(manga: SManga) = seriesRequest(manga.slug)

    private fun seriesRequest(slug: String) = GET("$apiUrl/series/by-slug/$slug", headers)

    override fun mangaDetailsParse(response: Response) = response.parseAs<SeriesDto>().toSManga()

    // ============================== Chapters ==============================
    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val series = response.parseAs<SeriesDto>()
        return series.chapters
            .filterNot { it.isLocked }
            .map { it.toSChapter(series.slug) }
            .reversed()
    }

    // =============================== Pages ================================
    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/series/${chapter.slugs.joinToString("/")}"

    // Pages are looked up by chapter id, which only the series answer contains
    override fun pageListRequest(chapter: SChapter): Request {
        val (mangaSlug, chapterSlug) = chapter.slugs
        return seriesRequest(mangaSlug).newBuilder().tag(ChapterSlug::class.java, ChapterSlug(chapterSlug)).build()
    }

    override fun pageListParse(response: Response): List<Page> {
        val slug = response.request.tag(ChapterSlug::class.java)!!.value
        val chapter = response.parseAs<SeriesDto>().chapters.firstOrNull { it.slug == slug }
            ?: throw Exception("الفصل غير موجود")

        return client.newCall(GET("$apiUrl/chapters/${chapter.id}/pages", headers)).execute()
            .parseAs<List<PageDto>>()
            .sortedBy { it.number }
            .mapIndexed { index, page -> Page(index, imageUrl = page.imageUrl) }
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    private class ChapterSlug(val value: String)

    companion object {
        private const val PAGE_SIZE = 30
    }
}
