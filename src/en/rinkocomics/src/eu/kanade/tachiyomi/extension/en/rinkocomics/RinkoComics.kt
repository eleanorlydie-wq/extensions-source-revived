package eu.kanade.tachiyomi.extension.en.rinkocomics

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale

class RinkoComics :
    HttpSource(),
    ConfigurableSource {

    override val name = "Rinko Comics"

    override val baseUrl = "https://rinkocomics.com"

    override val lang = "en"

    override val supportsLatest = true

    private val preferences by getPreferencesLazy()

    private var genresList: List<Genre> = emptyList()

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    override fun popularMangaRequest(page: Int): Request = GET(
        comicsUrl(page)
            .addQueryParameter(SORT_PARAM, "views")
            .build(),
        headers,
    )

    override fun popularMangaParse(response: Response): MangasPage = parseComicsPage(response)

    override fun latestUpdatesRequest(page: Int): Request = GET(
        comicsUrl(page)
            .addQueryParameter(SORT_PARAM, SortFilter.OPTIONS.first().second)
            .build(),
        headers,
    )

    override fun latestUpdatesParse(response: Response): MangasPage = parseComicsPage(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = comicsUrl(page)

        if (query.isNotBlank()) {
            url.addQueryParameter("q", query)
        }

        filters.forEach { filter ->
            when (filter) {
                is GenreFilter -> {
                    filter.state.filter { it.state }
                        .forEach { url.addQueryParameter("genres[]", it.slug) }
                }

                is SortFilter -> {
                    filter.toQuery()?.let { url.addQueryParameter(SORT_PARAM, it) }
                }

                else -> {}
            }
        }

        return GET(url.build(), headers)
    }

    override fun searchMangaParse(response: Response): MangasPage = parseComicsPage(response)

    override fun mangaDetailsParse(response: Response): SManga = parseMangaDetails(response.asJsoup())

    private fun parseMangaDetails(document: Document): SManga = SManga.create().apply {
        title = requireField(
            document.selectFirst("main h1")?.text(),
            "title",
        )

        thumbnail_url = document.selectFirst("meta[property=og:image]")?.attr("content")

        status = parseStatus(
            document.selectFirst("main dt:containsOwn(Status) + dd")?.text(),
        )

        genre = document.select("main dt:containsOwn(Type) + dd, main a[href*=/comics_genres/]")
            .map { it.text() }
            .distinct()
            .joinToString()

        description = document.selectFirst("#cwSynopsis")?.text()?.trim()

        initialized = true
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        val hideLocked = preferences.getBoolean(PREF_HIDE_LOCKED, false)

        val chapters = LinkedHashMap<String, SChapter>()
        fun addAll(items: List<SChapter>) {
            items.forEach { chapter ->
                if (!chapters.containsKey(chapter.url)) {
                    chapters[chapter.url] = chapter
                }
            }
        }

        addAll(parseChapterElements(document.select(CHAPTER_SELECTOR), hideLocked))

        val loadMoreBtn = document.selectFirst("#cwMoreChapters")
        val comicId = loadMoreBtn?.attr("data-comic-id").orEmpty()
        val nonce = extractNonce(document).orEmpty()
        var offset = loadMoreBtn?.attr("data-offset")?.toIntOrNull() ?: 0

        if (comicId.isNotBlank() && nonce.isNotBlank() && offset > 0) {
            val seen = HashSet<String>()
            while (true) {
                val elements = fetchMoreChapters(comicId, offset, nonce)
                // Hidden chapters count too, only a page that was already loaded ends the list
                if (elements.count { seen.add(it.outerHtml()) } == 0) break
                addAll(parseChapterElements(elements, hideLocked))
                if (elements.size < CHAPTERS_PER_PAGE) break
                offset += elements.size
            }
        }

        return chapters.values.toList()
    }

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        val pages = document.select("img.chapter-image").mapIndexedNotNull { index, element ->
            val imageUrl = element.attr("abs:data-src").ifBlank { element.attr("abs:src") }.trim()
            if (imageUrl.isBlank()) return@mapIndexedNotNull null
            Page(index, imageUrl = imageUrl)
        }

        if (pages.isEmpty()) {
            if (document.selectFirst("script#cwPages") != null) {
                throw Exception("This chapter only opens in the website's own reader. Read it in WebView.")
            }
            throw Exception("Chapter is locked or unavailable.")
        }

        return pages
    }

    override fun pageListRequest(chapter: SChapter): Request {
        if (chapter.url.contains(LOCK_SUFFIX)) {
            throw Exception("This chapter is locked. Use WebView to purchase it.")
        }
        return super.pageListRequest(chapter)
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    override fun getFilterList(): FilterList {
        val filters = mutableListOf<Filter<*>>()

        if (genresList.isNotEmpty()) {
            filters += GenreFilter(genresList)
        } else {
            filters += Filter.Header("Press reset to load genres")
        }

        filters += SortFilter()

        return FilterList(filters)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_LOCKED
            title = "Hide paid chapters"
            summary = "Hide locked/paid chapters from the list."
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    private fun comicsUrl(page: Int): HttpUrl.Builder {
        val url = if (page <= 1) {
            "$baseUrl/comic/"
        } else {
            "$baseUrl/comic/page/$page/"
        }
        return url.toHttpUrl().newBuilder()
    }

    private fun parseComicsPage(response: Response): MangasPage {
        val document = response.asJsoup()

        if (genresList.isEmpty()) {
            genresList = parseGenres(document)
        }

        val entries = document.select("#cwBrowse ul > li > a").mapNotNull { card ->
            val url = card.attr("abs:href").trim()
            if (url.isBlank()) return@mapNotNull null
            val title = requireField(card.selectFirst("> span:nth-of-type(2)")?.text(), "title")

            SManga.create().apply {
                setUrlWithoutDomain(url)
                this.title = title
                thumbnail_url = card.selectFirst("img")?.let { imageFromElement(it) }
            }
        }

        val hasNextPage = document.selectFirst("nav[aria-label=Pages] a.next") != null

        return MangasPage(entries, hasNextPage)
    }

    private fun parseGenres(document: Document): List<Genre> = document.select("#cwBrowse label > input[name='genres[]']")
        .mapNotNull { input ->
            val slug = input.attr("value").trim()
            val name = input.parent()?.text()?.trim().orEmpty()
            if (slug.isBlank() || name.isBlank()) null else Genre(name, slug)
        }

    private fun parseChapterElements(elements: List<Element>, hideLocked: Boolean): List<SChapter> {
        return elements.mapNotNull { element ->
            val permalink = element.attr("data-permalink").trim()
            val url = permalink.ifBlank { element.attr("href") }
            if (url.isBlank() || url == "#") return@mapNotNull null

            val name = element.selectFirst("> span > span:first-child")?.text()
                ?: element.attr("data-title")
            val dateText = element.selectFirst("> span > span:nth-child(2)")?.text()
            val locked = isLocked(element)

            if (locked && hideLocked) return@mapNotNull null

            SChapter.create().apply {
                setUrlWithoutDomain(url)
                this.name = name.trim()
                date_upload = parseDate(dateText)

                if (locked) {
                    this.name = "$LOCK_PREFIX${this.name}"
                    this.url += LOCK_SUFFIX
                }
            }
        }
    }

    private fun isLocked(element: Element): Boolean {
        val reason = element.attr("data-reason").lowercase(Locale.ROOT)
        if (reason.isNotBlank() && reason != "free") return true
        if (element.hasClass("is-locked")) return true

        val href = element.attr("href")
        return href.isBlank() || href == "#"
    }

    private fun fetchMoreChapters(
        comicId: String,
        offset: Int,
        nonce: String,
    ): List<Element> {
        val formBody = FormBody.Builder()
            .add("action", "load_more_chapters")
            .add("nonce", nonce)
            .add("comic_id", comicId)
            .add("offset", offset.toString())
            .add("order", "desc")
            .add("ui", "v2")
            .build()

        val xhrHeaders = headers.newBuilder()
            .add("X-Requested-With", "XMLHttpRequest")
            .build()
        val request = POST("$baseUrl/wp-admin/admin-ajax.php", xhrHeaders, formBody)
        val result = client.newCall(request).execute().parseAs<AjaxResponse>()
        if (!result.success) return emptyList()

        val html = result.data?.html.orEmpty()
        if (html.isBlank()) return emptyList()

        return Jsoup.parseBodyFragment(html, baseUrl).select("a.chapter-item")
    }

    private fun extractNonce(document: Document): String? {
        val match = NONCE_REGEX.find(document.html()) ?: return null
        return match.groupValues[1]
    }

    private fun parseStatus(status: String?): Int = when (status?.trim()?.lowercase(Locale.ROOT)) {
        "ongoing" -> SManga.ONGOING
        "completed" -> SManga.COMPLETED
        "hiatus" -> SManga.ON_HIATUS
        "season end" -> SManga.ON_HIATUS
        "cancelled", "canceled", "dropped" -> SManga.CANCELLED
        else -> SManga.UNKNOWN
    }

    private fun parseDate(date: String?): Long {
        date ?: return 0L
        return dateFormats.firstNotNullOfOrNull { formatter ->
            formatter.tryParse(date).takeIf { it != 0L }
        } ?: 0L
    }

    private fun imageFromElement(element: Element): String? {
        val imageUrl = when {
            element.hasAttr("data-src") -> element.attr("abs:data-src")
            element.hasAttr("data-lazy-src") -> element.attr("abs:data-lazy-src")
            else -> element.attr("abs:src")
        }
        return imageUrl.trim().ifEmpty { null }
    }

    private fun requireField(value: String?, label: String): String {
        val trimmed = value?.trim()
        if (trimmed.isNullOrBlank()) {
            throw Exception("Missing $label")
        }
        return trimmed
    }

    class Genre(name: String, val slug: String) : Filter.CheckBox(name)

    class GenreFilter(genres: List<Genre>) : Filter.Group<Genre>("Genres", genres)

    class SortFilter : Filter.Select<String>("Sort", OPTIONS.map { it.first }.toTypedArray()) {
        fun toQuery(): String? = OPTIONS.getOrNull(state)?.second

        companion object {
            val OPTIONS = listOf(
                Pair("Latest update", "updated"),
                Pair("Most viewed", "views"),
                Pair("Newest series", "new"),
                Pair("A-Z", "az"),
            )
        }
    }

    private val dateFormats = listOf(
        SimpleDateFormat("MMM d, yyyy", Locale.ENGLISH),
        SimpleDateFormat("MMMM d, yyyy", Locale.ENGLISH),
    )

    @Serializable
    private data class AjaxResponse(
        val success: Boolean = false,
        val data: AjaxData? = null,
    )

    @Serializable
    private data class AjaxData(
        val html: String? = null,
    )

    companion object {
        private const val PREF_HIDE_LOCKED = "hide_paid_chapters"
        private const val SORT_PARAM = "sort"
        private const val LOCK_PREFIX = "🔒 "
        private const val LOCK_SUFFIX = "#lock"
        private const val CHAPTER_SELECTOR = "#cwChapters a.chapter-item"
        private const val CHAPTERS_PER_PAGE = 20
        private val NONCE_REGEX = Regex(
            """comicworld_ajax\s*=\s*\{[^}]*"nonce"\s*:\s*"([^"]+)"""",
        )
    }
}
