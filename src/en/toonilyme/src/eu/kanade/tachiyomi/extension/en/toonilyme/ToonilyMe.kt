package eu.kanade.tachiyomi.extension.en.toonilyme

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
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

class ToonilyMe : HttpSource() {

    override val name = "Toonily.me"

    override val baseUrl = "https://toontop.io"

    override val lang = "en"

    override val supportsLatest = true

    private val apiUrl = "https://api.toontop.io"

    override val client = network.client.newBuilder()
        .rateLimit(2) { it.host == "toontop.io" || it.host == "api.toontop.io" }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // ============================== Popular ==============================

    override fun popularMangaRequest(page: Int): Request = searchMangaRequest(page, "", FilterList(SortFilter("views_today")))

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ============================== Latest ===============================

    override fun latestUpdatesRequest(page: Int): Request = searchMangaRequest(page, "", FilterList(SortFilter("latest")))

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // ============================== Search ===============================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$apiUrl/titles/search".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
        }.build()

        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val result = response.parseAs<DataDto<SearchDto>>().data

        return MangasPage(result.items.map { it.toSManga() }, result.pagination.hasNext)
    }

    // ============================== Details ==============================

    // The site redirects "/slug" and "/slug/chapter" to its current addresses
    override fun mangaDetailsParse(response: Response): SManga = response.parseTitle().toSManga()

    private fun Response.parseTitle(): TitleDto = extractNextJs<TitlePropsDto> { it is JsonObject && "initialManga" in it }
        ?.initialManga
        ?: throw Exception("Title not found")

    // ============================= Chapters ==============================

    // The page only embeds the newest chapters, but it holds the id the full list needs
    override fun chapterListParse(response: Response): List<SChapter> {
        val title = response.parseTitle()
        val url = "$apiUrl/titles/${title.id}/chapters".toHttpUrl().newBuilder()
            // The list is cached for a day without this
            .addQueryParameter("cv", System.currentTimeMillis().toString())
            .build()

        return client.newCall(GET(url, headers)).execute()
            .parseAs<DataDto<ChapterListDto>>()
            .data.chapters
            .map { it.toSChapter(title.slug) }
    }

    // =============================== Pages ===============================

    override fun pageListParse(response: Response): List<Page> {
        val chapter = response.extractNextJs<ChapterPropsDto> { it is JsonObject && "initialChapter" in it }
            ?.initialChapter
            ?: throw Exception("Chapter not found")

        return chapter.imageUrls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // ============================== Filters ==============================

    override fun getFilterList() = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        GenreFilter(),
    )
}
