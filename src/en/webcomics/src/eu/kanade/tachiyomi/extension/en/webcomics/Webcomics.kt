package eu.kanade.tachiyomi.extension.en.webcomics

import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.lib.randomua.addRandomUAPreference
import keiyoushi.lib.randomua.setRandomUserAgent
import keiyoushi.network.rateLimit
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

class Webcomics :
    HttpSource(),
    ConfigurableSource {

    override val name = "Webcomics"

    override val baseUrl = "https://webcomicsapp.com"

    private val apiUrl = "https://popeye.${baseUrl.substringAfterLast("/")}/api"

    private val webApiUrl = "https://official-website-api.${baseUrl.substringAfterLast("/")}/api/web/v4/book"

    override val lang = "en"

    override val supportsLatest = true

    override fun headersBuilder() = super.headersBuilder()
        .setRandomUserAgent()
        .set("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")

    private val webApiHeaders by lazy {
        headersBuilder()
            .set("Accept", "application/json, text/plain, */*")
            .set("Origin", baseUrl)
            .set("Referer", "$baseUrl/")
            .set("lang", "0") // English
            .build()
    }

    override val client = network.client.newBuilder()
        .rateLimit(3)
        .build()

    // ========================== Popular =====================================

    override fun popularMangaRequest(page: Int) = genreRequest(page, sort = "hottest")

    override fun popularMangaParse(response: Response): MangasPage {
        val payload = response.asJsoup().selectFirst("script#__NUXT_DATA__")!!.data().parseAs<JsonArray>()
        val bookList = payload.indexOfFirst { it is JsonObject && "list" in it && "pagination" in it }

        return payload.unflatten(bookList).parseAs<BookList>().toMangasPage()
    }

    private fun genreRequest(page: Int, genre: String = "all", status: String = "all", sort: String): Request = GET("$baseUrl/$lang/genres/$genre/$status/$sort/$page", headers)

    // Every value in the Nuxt payload is an index into the root array, negative ones are undefined
    private fun JsonArray.unflatten(index: Int): JsonElement = when (val value = getOrNull(index) ?: JsonNull) {
        is JsonObject -> JsonObject(value.mapValues { unflatten(it.value.jsonPrimitive.int) })
        is JsonArray -> JsonArray(value.map { unflatten(it.jsonPrimitive.int) })
        else -> value
    }

    // ========================== Latest =====================================

    override fun latestUpdatesRequest(page: Int) = genreRequest(page, sort = "newest")

    override fun latestUpdatesParse(response: Response) = popularMangaParse(response)

    // ========================== Search =====================================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        if (query.isNotBlank()) {
            return POST("$webApiUrl/search", webApiHeaders, SearchBody(query.trim(), page, 20).toJsonRequestBody())
        }

        return genreRequest(
            page,
            filters.firstInstanceOrNull<GenreFilter>()?.selected() ?: "all",
            filters.firstInstanceOrNull<StatusFilter>()?.selected() ?: "all",
            filters.firstInstanceOrNull<SortFilter>()?.selected() ?: "hottest",
        )
    }

    override fun searchMangaParse(response: Response): MangasPage {
        if (response.request.method == "POST") {
            return response.parseAs<DataWrapper<BookList>>().data.toMangasPage()
        }
        return popularMangaParse(response)
    }

    // ========================== Details ====================================

    override fun mangaDetailsRequest(manga: SManga): Request {
        val mangaId = manga.url.substringAfterLast("/")
        return POST("$webApiUrl/info", webApiHeaders, BookBody(mangaId).toJsonRequestBody())
    }

    override fun mangaDetailsParse(response: Response): SManga = response.parseAs<DataWrapper<BookDetails>>().data.toSManga()

    override fun getMangaUrl(manga: SManga) = "$baseUrl${manga.url}"

    // ========================== Chapter ====================================

    override fun chapterListRequest(manga: SManga): Request {
        val mangaId = manga.url.substringAfterLast("/")
        return GET("$apiUrl/chapter/list?manga_id=$mangaId", headers)
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val dto = response.parseAs<ChapterWrapper>()
        val manga = dto.manga

        return dto.chapters.map { chapter ->
            SChapter.create().apply {
                name = if (chapter.is_pay) "🔒 ${chapter.name}" else chapter.name
                date_upload = chapter.update_time
                chapter_number = chapter.index.toFloat()

                val chapterUrl = "$baseUrl/view".toHttpUrl().newBuilder()
                    .addPathSegment(manga.name.replace(WHITE_SPACE_REGEX, "-"))
                    .addPathSegment(chapter.index.toString())
                    .addPathSegment("${manga.manga_id}-${chapter.name.toPathSegment()}")
                    .build()

                setUrlWithoutDomain(chapterUrl.toString())
            }
        }.sortedBy(SChapter::chapter_number).reversed()
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl${chapter.url}"

    // ========================== Pages ====================================

    override fun pageListRequest(chapter: SChapter): Request {
        // /view/<manga name>/<chapter index>/<manga id>-<chapter name>
        val index = chapter.url.substringBeforeLast("/").substringAfterLast("/").toInt()
        val mangaId = chapter.url.substringAfterLast("/").substringBefore("-")

        // The API finds the chapter by its index when the chapter id is empty
        val body = ChapterDetailBody(mangaId, "", index).toJsonRequestBody()
        return POST("$webApiUrl/chapter/detail", webApiHeaders, body)
    }

    override fun pageListParse(response: Response): List<Page> {
        val result = response.parseAs<DataWrapper<ImageList>>()
        if (result.code != CODE_OK) {
            throw Exception("This chapter is locked on the site")
        }

        return result.data.images.mapIndexed { index, image ->
            Page(index, imageUrl = result.data.base_url + image.url)
        }
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    // ========================== Filters ==================================

    private open class SelectFilter(name: String, private val options: Array<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
        fun selected() = options[state].second
    }

    private class GenreFilter :
        SelectFilter(
            "Genre",
            arrayOf(
                "All" to "all",
                "Romance" to "romance",
                "Action" to "action",
                "Fantasy" to "fantasy",
                "BL" to "bl",
                "Eastern Fantasy" to "eastern-fantasy",
                "Eastern Romance" to "eastern-romance",
                "Drama" to "drama",
                "GL" to "gl",
                "LGBTQ+" to "lgbtq+",
                "Slice of Life" to "slice-of-life",
                "Comedy" to "comedy",
                "Horror" to "horror",
                "Mystery" to "mystery",
                "Sci-Fi" to "sci-fi",
            ),
        )

    private class StatusFilter :
        SelectFilter(
            "Status",
            arrayOf(
                "All" to "all",
                "Ongoing" to "ongoing",
                "Completed" to "completed",
            ),
        )

    private class SortFilter :
        SelectFilter(
            "Sort by",
            arrayOf(
                "Hottest" to "hottest",
                "Best-rated" to "best-rated",
                "Newest" to "newest",
            ),
        )

    override fun getFilterList() = FilterList(
        Filter.Header("Filters are ignored when searching by text"),
        GenreFilter(),
        StatusFilter(),
        SortFilter(),
    )

    // =============================== Utlis ====================================

    private fun String.toPathSegment(): String = this
        .replace(PUNCTUATION_REGEX, "")
        .replace(WHITE_SPACE_REGEX, "-")

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        screen.addRandomUAPreference()
    }

    companion object {
        val WHITE_SPACE_REGEX = """[\s]+""".toRegex()
        val PUNCTUATION_REGEX = "[\\p{Punct}]".toRegex()

        private const val CODE_OK = 1000
    }
}
