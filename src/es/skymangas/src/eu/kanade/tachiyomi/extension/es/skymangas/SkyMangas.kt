package eu.kanade.tachiyomi.extension.es.skymangas

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.rateLimit
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import kotlin.time.Duration.Companion.minutes

/**
 * SkyMangas is an Angular app whose pages no longer contain the listings or the
 * chapter images, so everything is read from the public API the site itself uses.
 */
class SkyMangas : HttpSource() {

    override val name = "SkyMangas"

    override val baseUrl = "https://skymangas.com"

    private val apiUrl = "$API_HOST/api/v1"

    override val lang = "es"

    override val supportsLatest = true

    // The API allows 100 requests per minute, images are not counted
    override val client = network.client.newBuilder()
        .rateLimit(90, 1.minutes) { it.toString().startsWith(apiUrl) && "/images/" !in it.encodedPath }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // ============================== Popular ===============================
    override fun popularMangaRequest(page: Int): Request = searchMangaRequest(page, "", FilterList(SortFilter()))

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // =============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int): Request = searchMangaRequest(page, "", FilterList(SortFilter().apply { state = 2 }))

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // =============================== Search ===============================
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val urlBuilder = "$apiUrl/manhuas/search".toHttpUrl().newBuilder()
            .addQueryParameter("availability", "readable")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("perPage", "24")
        if (query.isNotBlank()) urlBuilder.addQueryParameter("q", query.trim())

        filters.forEach { filter ->
            when (filter) {
                is SortFilter -> urlBuilder.addQueryParameter("sort", filter.value)
                is TypeFilter -> if (filter.state != 0) urlBuilder.addQueryParameter("originationId", filter.state.toString())
                is StatusFilter -> if (filter.state != 0) urlBuilder.addQueryParameter("statusId", filter.state.toString())
                is DemographicFilter -> if (filter.state != 0) urlBuilder.addQueryParameter("demographicId", filter.state.toString())
                is AuthorFilter -> if (filter.state.isNotBlank()) urlBuilder.addQueryParameter("author", filter.state)
                is GenreFilter -> {
                    val selected = filter.state.filter { it.state }.joinToString(",") { it.id.toString() }
                    if (selected.isNotEmpty()) urlBuilder.addQueryParameter("genres", selected)
                }
                is TagFilter -> {
                    val selected = filter.state.filter { it.state }.joinToString(",") { it.id.toString() }
                    if (selected.isNotEmpty()) urlBuilder.addQueryParameter("tags", selected)
                }
                else -> {}
            }
        }

        return GET(urlBuilder.build(), headers)
    }

    override fun getFilterList(): FilterList = FilterList(
        SortFilter(),
        TypeFilter(),
        StatusFilter(),
        DemographicFilter(),
        AuthorFilter(),
        GenreFilter(),
        TagFilter(),
    )

    override fun searchMangaParse(response: Response): MangasPage {
        val result = response.parseAs<PagedDto<MangaDto>>()
        return MangasPage(result.data.map { it.toSManga() }, result.hasNextPage())
    }

    // =========================== Manga Details ============================
    override fun getMangaUrl(manga: SManga): String = baseUrl + manga.url

    override fun mangaDetailsRequest(manga: SManga): Request = GET("$apiUrl/manhuas/${manga.url.substringAfterLast("/")}", headers)

    override fun mangaDetailsParse(response: Response): SManga = response.parseAs<DataDto<DetailsDto>>().data.toSManga()

    // ============================== Chapters ==============================
    override fun chapterListRequest(manga: SManga): Request = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val manga = response.parseAs<DataDto<DetailsDto>>().data
        val chapters = mutableListOf<SChapter>()
        var page = 1
        do {
            val request = GET("$apiUrl/chapters/manhua/${manga.id}?page=$page&perPage=100&sort=desc", headers)
            val result = client.newCall(request).execute().parseAs<PagedDto<ChapterDto>>()
            result.data.mapTo(chapters) { it.toSChapter(manga.slug) }
            page++
        } while (result.hasNextPage())
        return chapters
    }

    // =============================== Pages =================================
    override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url

    override fun pageListRequest(chapter: SChapter): Request = GET("$apiUrl/chapters/${chapter.url.removePrefix("/leer/")}", headers)

    override fun pageListParse(response: Response): List<Page> = response.parseAs<DataDto<PageListDto>>().data.pages
        .sortedBy { it.pageNumber }
        .mapIndexed { index, page -> Page(index, imageUrl = "$API_HOST${page.imageUrl}") }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()
}
