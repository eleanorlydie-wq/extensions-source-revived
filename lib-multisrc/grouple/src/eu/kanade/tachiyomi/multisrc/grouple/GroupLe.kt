package eu.kanade.tachiyomi.multisrc.grouple

import android.content.SharedPreferences
import android.widget.Toast
import androidx.preference.EditTextPreference
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.asObservable
import eu.kanade.tachiyomi.network.asObservableSuccess
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import rx.Observable
import java.io.IOException
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.regex.Pattern

abstract class GroupLe(
    override val name: String,
    override val baseUrl: String,
    final override val lang: String,
) : HttpSource(),
    ConfigurableSource {
    private val dateFormat = SimpleDateFormat("dd.MM.yy", Locale.ROOT)

    private val preferences: SharedPreferences by getPreferencesLazy()

    protected open val isNeedAuth = false

    override val supportsLatest = true

    override val client: OkHttpClient = network.client.newBuilder()
        .addNetworkInterceptor { chain ->
            val originalRequest = chain.request()
            val response = chain.proceed(originalRequest)
            if (originalRequest.url.toString().contains(baseUrl) && (
                    originalRequest.url.toString().contains("internal/redirect") || response.code == 301
                    )
            ) {
                if (originalRequest.url.toString().contains("/api/catalog/")) {
                    throw IOException("Смените домен: Поисковик > Расширения > $name > ⚙\uFE0F")
                }
                throw IOException(
                    "URL серии изменился. Перенесите/мигрируйте с $name на $name (или смежный с GroupLe), чтобы список глав обновился",
                )
            }
            response
        }
        .rateLimit(2)
        .build()

    private val uagent = preferences.getString(UAGENT_TITLE, UAGENT_DEFAULT)!!

    override fun headersBuilder() = Headers.Builder().apply {
        add("User-Agent", uagent)
        add("Referer", "$baseUrl/")
    }

    // ============================== Popular ==============================
    override fun popularMangaRequest(page: Int): Request = GET("$baseUrl/api/catalog/search?sortType=RATING&offset=${50 * (page - 1)}", headers)

    override fun popularMangaParse(response: Response): MangasPage {
        val result = response.parseAs<CatalogResponse>()

        return MangasPage(result.list.map { it.toSManga() }, result.hasNextPage)
    }

    // ============================== Latest ===============================
    override fun latestUpdatesRequest(page: Int): Request = GET("$baseUrl/api/catalog/search?sortType=DATE_UPDATE&offset=${50 * (page - 1)}", headers)

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // ============================== Search ===============================
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/api/catalog/search?offset=${50 * (page - 1)}".toHttpUrl().newBuilder()

        if (query.isNotEmpty()) {
            url.addQueryParameter("q", query)
        }

        (if (filters.isEmpty()) getFilterList() else filters).forEach { filter ->
            when (filter) {
                is GenreList -> filter.state.forEach { url.addFilter(it) }

                is CategoryList -> filter.state.forEach { url.addFilter(it) }

                is AgeList -> filter.state.forEach { url.addFilter(it) }

                is MoreList -> filter.state.forEach { url.addFilter(it) }

                is AdditionalFilterList -> filter.state.forEach { url.addFilter(it) }

                is OrderBy -> {
                    url.addQueryParameter(
                        "sortType",
                        arrayOf("RATING", "POPULARITY", "YEAR", "NAME", "DATE_CREATE", "DATE_UPDATE", "USER_RATING")[filter.state],
                    )
                }

                else -> {}
            }
        }

        return GET(url.build(), headers)
    }

    private fun HttpUrl.Builder.addFilter(filter: Genre) {
        val prefix = when (filter.state) {
            Filter.TriState.STATE_INCLUDE -> "include"
            Filter.TriState.STATE_EXCLUDE -> "exclude"
            else -> return
        }

        when (filter.id) {
            "s_ongoing" -> addQueryParameter("${prefix}ProductionStatuses", "PROGRESS")

            "s_completed" -> addQueryParameter("${prefix}ProductionStatuses", "FINISHED")

            "s_translated" -> addQueryParameter("${prefix}TranslationStatuses", "FINISHED")

            else -> if (filter.id.startsWith("el_")) {
                addQueryParameter("${prefix}ElementIds", filter.id.removePrefix("el_"))
            } else {
                addQueryParameter("${prefix}SearchFilter", filter.id.removePrefix("s_").uppercase(Locale.ROOT))
            }
        }
    }

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    override fun fetchSearchManga(
        page: Int,
        query: String,
        filters: FilterList,
    ): Observable<MangasPage> {
        if (query.startsWith("https://")) {
            val url = query.toHttpUrl()
            val titleId = url.pathSegments.firstOrNull()?.takeIf { it.isNotEmpty() } ?: throw Exception("Unsupported url")
            return fetchSearchManga(page, "$PREFIX_SLUG_SEARCH$titleId", filters)
        }

        return if (query.startsWith(PREFIX_SLUG_SEARCH)) {
            val realQuery = query.removePrefix(PREFIX_SLUG_SEARCH)
            client.newCall(GET("$baseUrl/$realQuery", headers)).asObservableSuccess().map { response ->
                val details = mangaDetailsParse(response)
                details.url = "/$realQuery"
                MangasPage(listOf(details), false)
            }
        } else {
            client.newCall(searchMangaRequest(page, query, filters)).asObservableSuccess().map(::searchMangaParse)
        }
    }

    // ============================== Details ==============================
    override fun mangaDetailsParse(response: Response): SManga = mangaDetailsParse(response.asJsoup())

    open fun mangaDetailsParse(document: Document): SManga {
        val manga = SManga.create()

        manga.title =
            document.selectFirst(".cr-hero-names__main")?.text() ?: document.selectFirst("meta[itemprop=name]")?.attr("content").orEmpty()

        val details = mutableMapOf<String, String>()
        document.selectFirst(".cr-hero .cr-info-details")?.children()?.forEach { element ->
            val title = element.selectFirst(".cr-info-details-item__title")?.text()?.lowercase(Locale.ROOT).orEmpty()
            val value = element.selectFirst(".cr-info-details-item__status")?.text()?.lowercase(Locale.ROOT).orEmpty()

            if (title.isNotEmpty() && value.isNotEmpty() && !details.containsKey(title)) {
                details[title] = value
            }
        }

        val releaseStatus = details["выпуск"] ?: ""
        val translationStatus = details["перевод"] ?: ""

        manga.status = when {
            releaseStatus.contains("продолж") || releaseStatus.contains("начат") -> SManga.ONGOING

            releaseStatus.contains("заверш") -> if (translationStatus.contains("заверш")) {
                SManga.COMPLETED
            } else {
                SManga.PUBLISHING_FINISHED
            }

            releaseStatus.contains("приост") || releaseStatus.contains("заморож") -> SManga.ON_HIATUS

            else -> SManga.UNKNOWN
        }

        val authorNames = mutableListOf<String>()
        val artistNames = mutableListOf<String>()
        document.select(".cr-main-person-item").forEach { person ->
            val role = person.selectFirst(".cr-main-person-item__role")?.text()?.lowercase(Locale.ROOT).orEmpty()
            val names = person.select(".cr-main-person-item__name").map { it.text() }.filter { it.isNotEmpty() }

            when {
                role.contains("автор") || role.contains("сценар") -> authorNames += names
                role.contains("худож") || role.contains("иллюст") -> artistNames += names
            }
        }
        manga.author = authorNames.distinct().joinToString().takeIf { it.isNotBlank() }
        manga.artist = artistNames.distinct().joinToString().takeIf { it.isNotBlank() }

        val category = document.selectFirst(".cr-hero-short-details a[href*=\"/list/category/\"]")?.text().orEmpty()
        val age = normalizeAgeRating(
            document.selectFirst(".cr-hero-short-details a[href*=\"/list/limitation/\"]")?.text().orEmpty(),
        )
        val tags = document.select(TAGS_SELECTOR).mapNotNull { tag ->
            tag.select("span").last()?.text()?.takeIf { it.isNotEmpty() }
        }

        manga.genre = listOf(category, age).asSequence()
            .plus(tags)
            .map { it.lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString()

        val altNames = document.select("#alt-names-dialog .modal-body .py-1")
            .mapNotNull { it.text().takeIf(String::isNotEmpty) }
            .distinct()
            .takeIf { it.isNotEmpty() }
            ?.let { "Альтернативные названия:\n${it.joinToString(" / ")}\n\n" } ?: ""

        val ratingValue = document.selectFirst(".cr-hero-rating .cr-hero-rating__value")?.text()?.toFloatOrNull()

        val ratingSummary = ratingValue?.let { rating ->
            val ratingVotes = document.selectFirst(".cr-hero-rating__text")?.text()?.filter { it.isDigit() } ?: "0"

            "${ratingToStars(rating)} $rating (голосов: $ratingVotes)\n"
        } ?: ""

        val descriptionText = document.selectFirst("div[itemprop=description].content-reset, .cr-description__content")?.text().orEmpty()

        manga.description = ratingSummary + altNames + descriptionText

        val thumbElement = document.selectFirst(".cr-hero-poster__img") ?: document.selectFirst(".cr-hero-overlay__bg")
        manga.thumbnail_url = thumbElement?.let { element ->
            element.absUrl("src").ifEmpty { element.absUrl("data-src") }
                .ifEmpty { element.absUrl("data-original") }
                .ifEmpty { element.absUrl("data-bg") }
        }.orEmpty()

        return manga
    }

    protected fun normalizeAgeRating(rawAgeValue: String): String = when (rawAgeValue) {
        "NC-17", "R18+" -> "18+"
        "R", "G", "PG" -> "16+"
        "PG-13" -> "12+"
        else -> rawAgeValue
    }

    protected fun ratingToStars(ratingValue: Float): String = when {
        ratingValue > 9.5f -> "★★★★★"
        ratingValue > 8.5f -> "★★★★✬"
        ratingValue > 7.5f -> "★★★★☆"
        ratingValue > 6.5f -> "★★★✬☆"
        ratingValue > 5.5f -> "★★★☆☆"
        ratingValue > 4.5f -> "★★✬☆☆"
        ratingValue > 3.5f -> "★★☆☆☆"
        ratingValue > 2.5f -> "★✬☆☆☆"
        ratingValue > 1.5f -> "★☆☆☆☆"
        ratingValue > 0.5f -> "✬☆☆☆☆"
        else -> "☆☆☆☆☆"
    }

    open class OrderBy :
        Filter.Select<String>(
            "Сортировка",
            arrayOf("По популярности", "Популярно сейчас", "По году", "По алфавиту", "Новинки", "По дате обновления", "По рейтингу"),
        )

    open class Genre(name: String, val id: String) : Filter.TriState(name)

    open class GenreList(genres: List<Genre>) : Filter.Group<Genre>("Жанры", genres)
    open class CategoryList(categories: List<Genre>) : Filter.Group<Genre>("Категории", categories)
    open class AgeList(ages: List<Genre>) : Filter.Group<Genre>("Возрастная рекомендация", ages)
    open class MoreList(more: List<Genre>) : Filter.Group<Genre>("Прочее", more)
    open class AdditionalFilterList(fils: List<Genre>) : Filter.Group<Genre>("Фильтры", fils)

    // ============================= Chapters ==============================
    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = if (manga.status != SManga.LICENSED) {
        client.newCall(chapterListRequest(manga)).asObservableSuccess().map { response -> chapterListParse(response, manga) }
    } else {
        Observable.error(Exception("Лицензировано - Нет глав"))
    }

    override fun chapterListParse(response: Response): List<SChapter> = throw UnsupportedOperationException("Not used")

    private fun chapterListParse(response: Response, manga: SManga): List<SChapter> {
        val document = response.asJsoup()

        authGuard(document)

        val rows = document.select("tr.item-row:has(td > a):has(td.date:not(.text-info))")
        if (rows.isEmpty()) {
            // Titles removed for copyright have no chapters, only a notice
            document.selectFirst(".cr-tab-content .alert:contains(запрещена)")?.let { throw Exception(it.text()) }
        }

        val chapterSearchParams = getChapterSearchParams(document)

        return rows.map { chapterFromElement(it, manga, chapterSearchParams) }
    }

    protected open fun getChapterSearchParams(document: Document): String {
        val scriptContent = document.selectFirst("script:containsData(user_hash)")?.data()
        val userHash = scriptContent?.let { USER_HASH_REGEX.find(it)?.groupValues?.get(1) }
        return userHash?.let { "?d=$it&mtr=true" } ?: "?mtr=true"
    }

    private fun chapterFromElement(element: Element, manga: SManga, chapterSearchParams: String): SChapter {
        val urlElement = element.selectFirst("a.chapter-link")!!
        val chapterInf = element.selectFirst("td.item-title")!!
        val urlText = urlElement.text()

        val chapter = SChapter.create()
        chapter.setUrlWithoutDomain(urlElement.absUrl("href") + chapterSearchParams)

        chapter.scanlator = chapterScanlatorFromElement(urlElement, element)

        chapter.name = urlText.removeSuffix(" новое").trim()
        if (manga.title.length > 25) {
            for (word in manga.title.split(' ')) {
                chapter.name = chapter.name.removePrefix(word).trim()
            }
        }
        val dots = chapter.name.indexOf("…")
        val numbers = chapter.name.findAnyOf(IntRange(0, 9).map { it.toString() })?.first ?: 0

        if (dots in 0 until numbers) {
            chapter.name = chapter.name.substringAfter("…").trim()
        }

        chapter.chapter_number = chapterInf.attr("data-num").toFloat() / 10

        chapter.date_upload = dateFormat.tryParse(element.select("td.d-none").last()?.text())
        return chapter
    }

    protected open fun chapterScanlatorFromElement(chapterLinkElement: Element, chapterRowElement: Element): String = chapterLinkElement.attr("title")
        .split(TRANSLATOR_ROLE_REGEX)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" & ")

    override fun prepareNewChapter(chapter: SChapter, manga: SManga) {
        when {
            EXTRA_REGEX.containsMatchIn(chapter.name) -> {
                if (chapter.name.substringAfter("Экстра").isBlank()) {
                    chapter.name = chapter.name.replaceFirst(
                        " ",
                        " - " + DecimalFormat("#,###.##").format(chapter.chapter_number).replace(",", ".") + " ",
                    )
                }
            }

            SINGLE_REGEX.containsMatchIn(chapter.name) -> {
                if (chapter.name.substringAfter("Сингл").isBlank()) {
                    chapter.name = DecimalFormat("#,###.##").format(chapter.chapter_number).replace(",", ".") + " " + chapter.name
                }
            }
        }
    }

    // =============================== Pages ===============================
    override fun fetchPageList(chapter: SChapter): Observable<List<Page>> = client.newCall(pageListRequest(chapter)).asObservable().map { response ->
        if (!response.isSuccessful) {
            response.close()
            // Guests get 404 and placeholder images instead of a chapter that needs an account
            if (response.code == 404) throw Exception(AUTH_MESSAGE)
            throw Exception("HTTP error ${response.code}")
        }
        pageListParse(response)
    }

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()

        authGuard(document)

        val html = document.html()

        val readerMark = when {
            html.contains("rm_h.readerInit(") -> "rm_h.readerInit("

            html.contains("rm_h.readerDoInit(") -> "rm_h.readerDoInit("

            !response.request.url.toString().contains(baseUrl) -> {
                throw Exception("Не удалось загрузить главу. Url: ${response.request.url}")
            }

            else -> {
                if (document.selectFirst("div.alert") != null || document.selectFirst("form.purchase-form") != null) {
                    throw Exception("Эта глава платная. Используйте сайт, чтобы купить и прочитать ее.")
                }
                throw Exception("Дизайн сайта обновлен, для дальнейшей работы необходимо обновление дополнения")
            }
        }

        val beginIndex = html.indexOf(readerMark)
        val endIndex = html.indexOf(");", beginIndex)
        val trimmedHtml = html.substring(beginIndex, endIndex)

        val m = PAGES_PATTERN.matcher(trimmedHtml)

        val pages = mutableListOf<Page>()

        var i = 0
        while (m.find()) {
            val host = m.group(1)!!
            val prefix = m.group(2)!!
            val path = m.group(3)!!
            var url = when {
                prefix.isEmpty() && path.startsWith("/static/") -> baseUrl + path
                prefix.endsWith("/manga/") -> host + path
                else -> prefix + host + path
            }
            if (!url.contains("://")) {
                url = "https:$url"
            }
            if (url.contains("one-way.work")) {
                // domain that does not need a token
                url = url.substringBefore("?")
            }
            pages.add(Page(i++, imageUrl = url.replace("//resh", "//h")))
        }
        return pages
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    override fun imageRequest(page: Page): Request {
        val imgHeader = Headers.Builder().apply {
            add("User-Agent", "Mozilla/5.0 (Windows NT 6.3; WOW64)")
            add("Referer", "$baseUrl/")
        }.build()
        return GET(page.imageUrl!!, imgHeader)
    }

    // ============================= Utilities =============================
    private fun authGuard(document: Document) {
        val isSignedIn = document.selectFirst(".user-avatar") != null ||
            document.select("script:containsData(current_user_id)").any { it.data().contains(SIGNED_IN_REGEX) }
        if (isSignedIn) return

        // The site marks each title that is closed to guests
        if (isNeedAuth || document.selectFirst("script:containsData(viewSettings)")?.data()?.contains(GUEST_BLOCK_REGEX) == true) {
            throw Exception(AUTH_MESSAGE)
        }
    }

    override fun setupPreferenceScreen(screen: androidx.preference.PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = UAGENT_TITLE
            title = UAGENT_TITLE
            summary = uagent
            setDefaultValue(UAGENT_DEFAULT)
            dialogTitle = UAGENT_TITLE
            setOnPreferenceChangeListener { _, _ ->
                Toast.makeText(
                    screen.context,
                    "Для смены User-Agent необходимо перезапустить приложение с полной остановкой.",
                    Toast.LENGTH_LONG,
                ).show()
                true
            }
        }.let(screen::addPreference)
    }

    companion object {
        private const val UAGENT_TITLE = "User-Agent(для некоторых стран)"
        private const val UAGENT_DEFAULT = "arora"
        const val PREFIX_SLUG_SEARCH = "slug:"
        private const val AUTH_MESSAGE = "Для просмотра контента необходима авторизация через WebView\uD83C\uDF0E"
        private const val TAGS_SELECTOR = ".creation-element-tags__item:not(.creation-element-tags__item--misc), .cr-tags .cr-tags__item"
        private val SIGNED_IN_REGEX = Regex("""window\.current_user_id\s*=[^=]""")
        private val GUEST_BLOCK_REGEX = Regex("""'blockedForAnonymous',[^}]*?enabled:\s*true""")
        private val TRANSLATOR_ROLE_REGEX = Regex("""\s*\(?Переводчик\)?\s*(?:,|$)""")
        private val USER_HASH_REGEX = "user_hash.+'(.+)'".toRegex()
        private val EXTRA_REGEX = Regex("""\s*([0-9]+\sЭкстра)\s*""")
        private val SINGLE_REGEX = Regex("""\s*Сингл\s*""")

        // One page is ['host','prefix',"path",width,height,'']. Anchored on "[" because the quoted
        // field that ends each entry would otherwise be taken as the start of the next one.
        private val PAGES_PATTERN: Pattern = Pattern.compile("""\[\s*'([^']*)'\s*,\s*'([^']*)'\s*,\s*"([^"]*)"""")
    }
}
