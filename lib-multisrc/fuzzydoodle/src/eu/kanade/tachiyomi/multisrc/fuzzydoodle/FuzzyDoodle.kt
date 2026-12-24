package eu.kanade.tachiyomi.multisrc.fuzzydoodle

import android.util.Log
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.applicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.util.Calendar
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/*
 * https://github.com/jhin1m/fuzzy-doodle
 */
abstract class FuzzyDoodle(
    override val name: String,
    override val baseUrl: String,
    override val lang: String,
) : HttpSource() {

    override val supportsLatest = true

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // Popular
    override fun popularMangaRequest(page: Int) = GET("$baseUrl/manga?page=$page", headers)

    open fun popularMangaSelector() = "div#card-real"
    open fun popularMangaNextPageSelector() = "ul.pagination > li:last-child:not(.pagination-disabled)"

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()

        launchIO { fetchFilters(document) }

        val entries = document.select(popularMangaSelector())
            .filterNot { it.isBlocked() }
            .map(::popularMangaFromElement)
            .withoutBlocked()
        val hasNextPage = document.selectFirst(popularMangaNextPageSelector()) != null

        return MangasPage(entries, hasNextPage)
    }

    open fun popularMangaFromElement(element: Element) = SManga.create().apply {
        setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
        title = element.selectFirst("h2.text-sm, h3.text-sm, .ls-title")!!.text()
        thumbnail_url = element.selectFirst("img")?.imgAttr()
    }

    // latest
    protected open val latestFromHomePage = false

    override fun latestUpdatesRequest(page: Int) = if (latestFromHomePage) {
        latestHomePageRequest(page)
    } else {
        latestPageRequest(page)
    }

    protected open fun latestHomePageRequest(page: Int) = GET("$baseUrl/?page=$page", headers)

    protected open fun latestPageRequest(page: Int) = GET("$baseUrl/latest?page=$page", headers)

    open fun latestUpdatesSelector() = if (latestFromHomePage) {
        "section:has(h2:containsOwn(Recent Chapters)) div#card-real," +
            " section:has(h2:containsOwn(Chapitres récents)) div#card-real," +
            " section:has(#ls-latest-title) .ls-card"
    } else {
        popularMangaSelector()
    }

    open fun latestUpdatesNextPageSelector() = popularMangaNextPageSelector()
    open fun latestUpdatesFromElement(element: Element) = popularMangaFromElement(element)

    override fun latestUpdatesParse(response: Response): MangasPage {
        launchIO { fetchFilters() }

        val document = response.asJsoup()
        val entries = document.select(latestUpdatesSelector())
            .filterNot { it.isBlocked() }
            .map(::latestUpdatesFromElement)
            .withoutBlocked()
        // the first home page can come without a pagination bar
        val isFirstHomePage = latestFromHomePage && response.request.url.queryParameter("page") == "1"
        val hasNextPage = isFirstHomePage || document.selectFirst(latestUpdatesNextPageSelector()) != null

        return MangasPage(entries, hasNextPage)
    }

    // search
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder().apply {
            addQueryParameter("title", query.trim())
            filters.filterIsInstance<UrlPartFilter>().forEach {
                it.addUrlParameter(this)
            }
            if (page > 1) {
                addQueryParameter("page", page.toString())
            }
        }.build()

        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response) = popularMangaParse(response)
    open fun searchMangaSelector() = popularMangaSelector()
    open fun searchMangaFromElement(element: Element) = popularMangaFromElement(element)
    open fun searchMangaNextPageSelector() = popularMangaNextPageSelector()

    // filters
    protected var typeList = listOf<Pair<String, String>>()
    protected var statusList = listOf<Pair<String, String>>()
    protected var genreList = listOf<Pair<String, String>>()
    private var fetchFilterAttempts = 0

    protected suspend fun fetchFilters(document: Document? = null) {
        if (fetchFilterAttempts < 3 && (typeList.isEmpty() || statusList.isEmpty() || genreList.isEmpty())) {
            try {
                val doc = document ?: client.newCall(filtersRequest())
                    .await()
                    .asJsoup()

                parseFilters(doc)
            } catch (e: Exception) {
                Log.e("$name: Filters", e.stackTraceToString())
            }
            fetchFilterAttempts++
        }
    }

    protected open fun filtersRequest() = GET("$baseUrl/manga", headers)

    protected open fun parseFilters(document: Document) {
        typeList = document.select("select[name=type] > option").map {
            it.ownText() to it.attr("value")
        }
        statusList = document.select("select[name=status] > option").map {
            it.ownText() to it.attr("value")
        }
        genreList = document.select("div.grid > div.flex:has(> input[name=genre[]])").mapNotNull {
            val label = it.selectFirst("label")?.ownText()
                ?: return@mapNotNull null
            val value = it.selectFirst("input")?.attr("value")
                ?: return@mapNotNull null

            label to value
        }
    }

    override fun getFilterList(): FilterList {
        val filters = mutableListOf<Filter<*>>()
        val genreList = genreList.filterNot { (label, value) -> isBlocked("$label $value") }

        if (typeList.isNotEmpty()) {
            filters.add(TypeFilter(typeList))
        }
        if (statusList.isNotEmpty()) {
            filters.add(StatusFilter(statusList))
        }
        if (genreList.isNotEmpty()) {
            filters.add(GenreFilter(genreList))
        }
        if (filters.size < 3) {
            filters.add(0, Filter.Header("Press 'reset' to load more filters"))
        }

        return FilterList(filters)
    }

    private val scope = CoroutineScope(Dispatchers.IO)

    protected fun launchIO(block: suspend () -> Unit) = scope.launch { block() }

    // details
    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        throwIfBlocked(isBlocked(document, response.request.url))
        return mangaDetailsParse(document)
    }

    private fun mangaDetailsParse(document: Document) = SManga.create().apply {
        val genres = mutableListOf<String>()
        with(document.selectFirst(DETAILS)!!) {
            thumbnail_url = selectFirst("div.relative img")?.imgAttr()
            title = selectFirst("div.flex > h1, div.flex > h2")!!.ownText()
            genres.addAll(select(GENRE_LINKS).eachText())
            description = buildString {
                selectFirst("div:has(> #description)")?.clone()?.let {
                    it.selectFirst("span.font-semibold")?.remove()
                    it.select("#show-more").remove()
                    append(it.text())
                }
                selectFirst("div.flex > h1 + div > span.text-sm, div.flex > h2 + div > span.text-sm")?.text()?.let {
                    if (it.isNotEmpty()) {
                        append("\n\n")
                        append("Alternative Title: ")
                        append(it)
                    }
                }
            }.trim()
        }
        document.selectFirst("div#buttons + div.hidden, div:has(> div#buttons) + div.flex")?.run {
            status = (getInfo("Status") ?: getInfo("Statut")).parseStatus()
            artist = (getInfo("Artist") ?: getInfo("المؤلف") ?: getInfo("Artiste")).removePlaceHolder()
            author = (getInfo("Author") ?: getInfo("الرسام") ?: getInfo("Auteur")).removePlaceHolder()
            (getInfo("Type") ?: getInfo("النوع"))?.also { genres.add(0, it) }
        }
        genre = genres.joinToString()
    }

    protected open fun String?.parseStatus(): Int {
        this ?: return SManga.UNKNOWN

        return when {
            listOf("ongoing", "مستمر", "en cours").any { contains(it, true) } -> SManga.ONGOING
            listOf("dropped", "cancelled", "متوقف").any { contains(it, true) } -> SManga.CANCELLED
            listOf("completed", "مكتمل", "terminé").any { contains(it, true) } -> SManga.COMPLETED
            listOf("hiatus").any { contains(it, true) } -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
    }

    protected fun Element.getInfo(text: String): String? = selectFirst("p:has(span:containsOwn($text)) span.capitalize")
        ?.ownText()

    protected fun String?.removePlaceHolder(): String? = takeUnless { it == "-" }

    // chapters
    override fun chapterListParse(response: Response): List<SChapter> {
        val originalUrl = response.request.url.toString()

        val chapterList = buildList {
            var page = 1
            do {
                val doc = when {
                    isEmpty() -> response

                    // First page
                    else -> {
                        page++
                        client.newCall(GET("$originalUrl?page=$page", headers)).execute()
                    }
                }.use {
                    if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                    it.asJsoup()
                }
                if (page == 1) throwIfBlocked(isBlocked(doc, response.request.url))

                addAll(doc.select(chapterListSelector()).map(::chapterFromElement))
            } while (doc.selectFirst(chapterListNextPageSelector()) != null)
        }

        return chapterList
    }

    open fun chapterListSelector() = "div#chapters-list > a[href]"
    protected fun chapterListNextPageSelector() = latestUpdatesNextPageSelector()

    open fun chapterFromElement(element: Element) = SChapter.create().apply {
        setUrlWithoutDomain(element.absUrl("href"))
        name = element.selectFirst("#item-title, span")!!.ownText()
        date_upload = element.selectFirst("span.text-gray-500")?.text().parseRelativeDate()
    }

    // from madara
    protected open fun String?.parseRelativeDate(): Long {
        this ?: return 0L

        val number = numberRegex.find(this)?.value?.toIntOrNull() ?: return 0L
        val cal = Calendar.getInstance()

        return when {
            listOf("detik", "segundo", "second", "วินาที").any { contains(it, true) } -> {
                cal.apply { add(Calendar.SECOND, -number) }.timeInMillis
            }

            listOf("menit", "dakika", "min", "minute", "minuto", "นาที", "دقائق").any { contains(it, true) } -> {
                cal.apply { add(Calendar.MINUTE, -number) }.timeInMillis
            }

            listOf("jam", "saat", "heure", "hora", "hour", "ชั่วโมง", "giờ", "ore", "ساعة", "小时").any { contains(it, true) } -> {
                cal.apply { add(Calendar.HOUR, -number) }.timeInMillis
            }

            listOf("hari", "gün", "jour", "día", "dia", "day", "วัน", "ngày", "giorni", "أيام", "天").any { contains(it, true) } -> {
                cal.apply { add(Calendar.DAY_OF_YEAR, -number) }.timeInMillis
            }

            listOf("week", "sema").any { contains(it, true) } -> {
                cal.apply { add(Calendar.WEEK_OF_YEAR, -number) }.timeInMillis
            }

            listOf("month", "mes", "mois").any { it in this } -> {
                cal.apply { add(Calendar.MONTH, -number) }.timeInMillis
            }

            listOf("year", "año", " an").any { it in this } -> {
                cal.apply { add(Calendar.YEAR, -number) }.timeInMillis
            }

            else -> 0L
        }
    }

    // pages
    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        // /manga/title/1 belongs to /manga/title
        val segments = response.request.url.pathSegments
        throwIfBlocked(isBlocked("${document.title()} $segments") || isBlockedTitle(segments.dropLast(1).toPath()))
        return document.select("div#chapter-container > img").mapIndexed { idx, img ->
            Page(idx, imageUrl = img.imgAttr())
        }
    }

    private fun Element.imgAttr(): String = when {
        hasAttr("srcset") -> attr("srcset").substringBefore(" ")
        hasAttr("data-cfsrc") -> absUrl("data-cfsrc")
        hasAttr("data-src") -> absUrl("data-src")
        hasAttr("data-lazy-src") -> absUrl("data-lazy-src")
        else -> absUrl("src")
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // blocked content, hard-coded and not configurable

    /**
     * Not every site shows the genres in its lists, so each new title's own page is asked for them, once.
     * Only turn this off for a site whose genre list has none of the blocked genres. Its titles are then only
     * checked when they are opened.
     */
    protected open val checkListedTitles = true

    private val checker by lazy {
        Executors.newFixedThreadPool(4) { Thread(it, name).apply { isDaemon = true } }
    }

    // Title path to "is blocked", renewed each time the title is opened. Rename the file when BLOCKED_CONTENT changes.
    private val checkedTitles by lazy { applicationContext.getSharedPreferences("source_${id}_blocked", 0x0000) }

    // A title that cannot be checked is left out and asked again next time.
    private fun List<SManga>.withoutBlocked(): List<SManga> {
        if (isEmpty()) return this

        val checks = map { checker.submit(Callable { runCatching { isBlockedTitle(it.url) } }) }.map { it.get() }
        if (checks.all { it.isFailure }) checks.first().getOrThrow()

        return filterIndexed { i, _ -> checks[i].getOrNull() == false }
    }

    private fun isBlockedTitle(path: String): Boolean {
        if (!checkListedTitles || checkedTitles.contains(path)) return checkedTitles.getBoolean(path, false)

        return client.newCall(GET(baseUrl + path, headers)).execute().use {
            if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
            isBlocked(it.asJsoup(), it.request.url, path)
        }
    }

    private fun isBlocked(titlePage: Document, url: HttpUrl, path: String = url.pathSegments.toPath()): Boolean {
        val manga = mangaDetailsParse(titlePage)
        val genreLinks = titlePage.selectFirst(DETAILS)!!.select(GENRE_LINKS).eachAttr("href")
        if (checkListedTitles && genreLinks.isEmpty()) throw Exception("This title has no genres, so it cannot be checked")
        val blocked = isBlocked("${manga.title} ${manga.genre} ${manga.description} $genreLinks ${url.pathSegments}")
        checkedTitles.edit().putBoolean(path, blocked).apply()
        return blocked
    }

    private fun List<String>.toPath() = joinToString("/", "/")

    // Some sites put the genres of a list entry right behind its card
    private fun Element.isBlocked() = isBlocked(outerHtml() + nextElementSibling()?.takeIf { it.tagName() == "span" }?.outerHtml())

    private fun isBlocked(text: String) = BLOCKED_CONTENT.containsMatchIn(text)

    private fun throwIfBlocked(blocked: Boolean) {
        if (blocked) throw Exception("This title is blocked")
    }

    companion object {
        private const val DETAILS = "main > section > div"
        private const val GENRE_LINKS = "div.flex > a.inline-block"

        private val BLOCKED_CONTENT = listOf(
            "loli(s|tas?|[ck]ons?)?",
            "shota(s|[ck]ons?)?",
            "toddler[ -]?[ck]on",
            "pre[ -]?teens?",
            "under[ -]?aged?",
            "shoujo[ -]?kyouiku",
            "(ال)?لول[يی](تا|[كک]ون)?",
            "(ال)?شوتا([كک]ون)?",
            "(ال)?قاصر(ة|ات|ون|ين)?",
            // only with its vowel sign, without it the word is "palace"
            "(ال)?قُصَ?ّ?َ?ر",
        ).joinToString("|", """(?<![\p{L}\p{N}])(""", """)(?![\p{L}\p{N}])""")
            // Japanese has no spaces between words, so only a longer katakana word is another word
            .plus("""|(?<![ァ-ー])(ロリ(コン|ータ)?|ショタ(コン)?)+(?![ァ-ー])""")
            .toRegex(RegexOption.IGNORE_CASE)

        private val numberRegex = Regex("""(\d+)""")
    }
}
