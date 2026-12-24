package eu.kanade.tachiyomi.extension.ru.desu

import android.content.SharedPreferences
import android.widget.Toast
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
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
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import rx.Observable
import kotlin.text.matches

class Desu :
    HttpSource(),
    ConfigurableSource {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    override val name = "Desu"

    override val id: Long = 6684416167758830305

    private val preferences: SharedPreferences = getPreferences {
        this.getString(DOMAIN_PREF, DOMAIN_DEFAULT)?.let { domain ->
            if (!domain.matches(URL_REGEX)) {
                this.edit()
                    .putString(DOMAIN_PREF, DOMAIN_DEFAULT)
                    .apply()
            }
        }
        this.getString(DEFAULT_DOMAIN_PREF, null).let { prefDefaultDomain ->
            if (prefDefaultDomain != DOMAIN_DEFAULT) {
                this.edit()
                    .putString(DOMAIN_PREF, DOMAIN_DEFAULT)
                    .putString(DEFAULT_DOMAIN_PREF, DOMAIN_DEFAULT)
                    .apply()
            }
        }
    }

    override val baseUrl = preferences.getString(DOMAIN_PREF, DOMAIN_DEFAULT)!!

    override val lang = "ru"

    override val supportsLatest = true

    override fun headersBuilder() = Headers.Builder().apply {
        add("User-Agent", "Tachiyomi")
        add("Referer", baseUrl)
    }

    override val client: OkHttpClient =
        network.client.newBuilder()
            .rateLimit(3) { it.host == baseUrlHost }
            .build()

    private fun MangaDetDto.toSManga(): SManga {
        val ratingValue = score?.value ?: 0f
        val ratingStar = when {
            ratingValue > 9.5 -> "★★★★★"
            ratingValue > 8.5 -> "★★★★✬"
            ratingValue > 7.5 -> "★★★★☆"
            ratingValue > 6.5 -> "★★★✬☆"
            ratingValue > 5.5 -> "★★★☆☆"
            ratingValue > 4.5 -> "★★✬☆☆"
            ratingValue > 3.5 -> "★★☆☆☆"
            ratingValue > 2.5 -> "★✬☆☆☆"
            ratingValue > 1.5 -> "★☆☆☆☆"
            ratingValue > 0.5 -> "✬☆☆☆☆"
            else -> "☆☆☆☆☆"
        }

        val rawAgeStop = when (content_rating) {
            null, "no" -> ""
            else -> content_rating.replace("_plus", "+")
        }

        val category = when (kind) {
            "manga" -> "Манга"
            "manhwa" -> "Манхва"
            "manhua" -> "Маньхуа"
            "comics" -> "Комикс"
            "one_shot" -> "Ваншот"
            else -> "Манга"
        }

        var altName = ""

        if (!synonyms.isNullOrEmpty()) {
            altName = "Альтернативные названия:\n" +
                synonyms.joinToString(" / ") +
                "\n\n"
        }

        return SManga.create().apply {
            title = if (isEng.equals("rus")) {
                russian
            } else {
                name
            }
            url = "/$id"
            thumbnail_url = cover?.preview
            description = if (isEng.equals("rus")) {
                name
            } else {
                russian
            } + "\n" + ratingStar + " " + ratingValue + " (голосов: " +
                (score?.votes ?: 0) + ")\n" + altName + this@toSManga.description.orEmpty()
            genre = (listOf(category, rawAgeStop) + genres.map { it.name }).filter { it.isNotEmpty() }.joinToString { it.trim() }
            status = when (trans_status) {
                "continued" -> SManga.ONGOING

                "completed" -> SManga.COMPLETED

                else -> when (this@toSManga.status) {
                    "ongoing" -> SManga.ONGOING

                    "released" -> SManga.COMPLETED

                    //  "copyright" -> SManga.LICENSED  Hides available chapters!
                    else -> SManga.UNKNOWN
                }
            }
            author = authors.joinToString { it.name }.ifEmpty { null }
        }
    }

    override fun popularMangaRequest(page: Int) = GET("$baseUrl/manga/?order_by=popular&page=$page", headers)

    override fun popularMangaParse(response: Response) = searchMangaParse(response)

    override fun latestUpdatesRequest(page: Int) = GET("$baseUrl/manga/?order_by=updated&page=$page", headers)

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        if (query.isNotEmpty()) {
            return textSearchRequest(query)
        }

        val url = "$baseUrl/manga/".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())

        val types = mutableListOf<Type>()
        val genres = mutableListOf<Genre>()
        (if (filters.isEmpty()) getFilterList() else filters).forEach { filter ->
            when (filter) {
                is OrderBy -> url.addQueryParameter("order_by", arrayOf("popular", "updated", "name")[filter.state])
                is TypeList -> filter.state.forEach { type -> if (type.state) types.add(type) }
                is GenreList -> filter.state.forEach { genre -> if (genre.state) genres.add(genre) }
                else -> {}
            }
        }

        if (types.isNotEmpty()) {
            url.addQueryParameter("kinds", types.joinToString(",") { it.id })
        }
        if (genres.isNotEmpty()) {
            url.addQueryParameter("genres", genres.joinToString(",") { it.id })
        }
        return GET(url.build(), headers)
    }

    // The site answers a text search with one list, without pages or filters
    private fun textSearchRequest(query: String): Request {
        val body = FormBody.Builder()
            .add("q", query)
            .add("type", "manga")
            .add("_xfToken", "")
            .add("_xfRequestUri", "/manga/")
            .add("_xfNoRedirect", "1")
            .add("_xfResponseType", "json")
            .build()
        val searchHeaders = headersBuilder()
            .add("X-Requested-With", "XMLHttpRequest")
            .add("X-Ajax-Referer", "$baseUrl/manga/")
            .build()
        return POST("$baseUrl/manga/search/", searchHeaders, body)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        if (response.request.method == "POST") {
            val document = Jsoup.parseBodyFragment(response.parseAs<SearchDto>().templateHtml, baseUrl)
            return MangasPage(document.select("li.AniMangaSearchCard").map(::textSearchMangaFromElement), false)
        }

        val document = response.asJsoup()
        val mangas = document.select("ol.memberList > li.memberListItem").map(::catalogMangaFromElement)
        val hasNextPage = document.selectFirst("span.pageNavHeader")?.text()
            ?.let(PAGE_COUNTER_REGEX::find)
            ?.destructured
            ?.let { (current, last) -> current.toInt() < last.toInt() }
            ?: false

        return MangasPage(mangas, hasNextPage)
    }

    private fun catalogMangaFromElement(element: Element) = SManga.create().apply {
        val link = element.selectFirst("h3 a.animeTitle")!!
        val russianName = element.selectFirst("div.dimmed span")?.text().orEmpty()
        url = "/${link.mangaId()}"
        title = if (isEng.equals("rus")) russianName.ifEmpty { link.text() } else link.text()
        thumbnail_url = element.selectFirst("span.img")?.attr("style")
            ?.let { COVER_REGEX.find(it)?.groupValues?.get(1) }
    }

    private fun textSearchMangaFromElement(element: Element) = SManga.create().apply {
        val originalName = element.selectFirst(".AniMangaSearchCard__subtitle")?.text().orEmpty()
        val russianName = element.selectFirst(".AniMangaSearchCard__title")?.text().orEmpty()
        url = "/${element.selectFirst("a.AniMangaSearchCard__link")!!.mangaId()}"
        title = if (isEng.equals("rus")) russianName.ifEmpty { originalName } else originalName.ifEmpty { russianName }
        thumbnail_url = element.selectFirst("img.AniMangaSearchCard__cover")?.absUrl("src")
            ?.replace("/covers/x120/", "/covers/preview/")
    }

    // manga/onepunch-man.48/ -> 48
    private fun Element.mangaId() = attr("href").substringBefore("?").trimEnd('/').substringAfterLast(".")

    // Entries opened from a link were saved as /onepunch-man.48, all others as /48
    private val SManga.apiId get() = url.substringAfterLast("/").substringAfterLast(".")

    private fun titleDetailsRequest(manga: SManga): Request = GET("$baseUrl$API_URL/${manga.apiId}/", headers)

    // Workaround to allow "Open in browser" use the real URL.
    override fun fetchMangaDetails(manga: SManga): Observable<SManga> = client.newCall(titleDetailsRequest(manga))
        .asObservableSuccess()
        .map { response ->
            mangaDetailsParse(response).apply { initialized = true }
        }

    override fun mangaDetailsRequest(manga: SManga): Request = GET(baseUrl + "/manga" + manga.url, headers)

    override fun mangaDetailsParse(response: Response) = response.parseAs<MangaWrapperDto>().manga.toSManga()

    override fun chapterListRequest(manga: SManga): Request = GET("$baseUrl$API_URL/${manga.apiId}/chapters", headers)

    override fun chapterListParse(response: Response): List<SChapter> {
        // /api/manga/48/chapters -> 48
        val cid = response.request.url.pathSegments[2]
        return response.parseAs<ChapterListDto>().chapters.map { chapter ->
            val ch = chapter.number
            val vol = chapter.volume
            SChapter.create().apply {
                name = "$vol. Глава $ch ${chapter.title.orEmpty()}"
                // #apiChapter - JSON API url to automatically delete when chapter is opened in browser
                url = "/manga/$cid/vol$vol/ch$ch/rus" + "#apiChapter/$cid/chapter/${chapter.id}"
                chapter_number = ch.toFloatOrNull() ?: -1f
                date_upload = chapter.publish_date * 1000L
            }
        }
    }

    override fun pageListRequest(chapter: SChapter): Request {
        val apiPath = chapter.url.substringAfterLast("#apiChapter").replace("/chapter/", "/chapters/")
        return GET(baseUrl + API_URL + apiPath, headers)
    }

    override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url.substringBeforeLast("#apiChapter")

    override fun pageListParse(response: Response): List<Page> = response.parseAs<ChapterWrapperDto>().chapter.pages
        .mapIndexed { i, page ->
            Page(i, "", page.url.replace(Regex("(?<=\\.)desu\\..+(?=/manga/)"), baseUrl.substringAfter("://")))
        }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    private fun searchMangaByIdRequest(id: String): Request = GET("$baseUrl$API_URL/$id/", headers)

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (query.startsWith("https://")) {
            val url = query.toHttpUrl()
            if (url.host != baseUrlHost) {
                throw Exception("Unsupported url")
            }
            val titleid = url.pathSegments[1]
            return fetchSearchManga(page, "$PREFIX_SLUG_SEARCH$titleid", filters)
        }
        return if (query.startsWith(PREFIX_SLUG_SEARCH)) {
            // onepunch-man.48 -> 48
            val realQuery = query.removePrefix(PREFIX_SLUG_SEARCH).substringAfterLast(".")
            client.newCall(searchMangaByIdRequest(realQuery))
                .asObservableSuccess()
                .map { response ->
                    val details = mangaDetailsParse(response)
                    details.url = "/$realQuery"
                    MangasPage(listOf(details), false)
                }
        } else {
            client.newCall(searchMangaRequest(page, query, filters))
                .asObservableSuccess()
                .map { response ->
                    searchMangaParse(response)
                }
        }
    }

    private class OrderBy :
        Filter.Select<String>(
            "Сортировка",
            arrayOf("Популярность", "Дата", "Имя"),
        )

    private class GenreList(genres: List<Genre>) : Filter.Group<Genre>("Жанр", genres)

    private class TypeList(types: List<Type>) : Filter.Group<Type>("Тип", types)

    private class Type(name: String, val id: String) : Filter.CheckBox(name)

    private class Genre(name: String, val id: String) : Filter.CheckBox(name)

    override fun getFilterList() = FilterList(
        Filter.Header("Фильтры не действуют при поиске по названию"),
        OrderBy(),
        TypeList(getTypeList()),
        GenreList(getGenreList()),
    )

    private fun getTypeList() = listOf(
        Type("Манга", "manga"),
        Type("Манхва", "manhwa"),
        Type("Маньхуа", "manhua"),
        Type("Ваншот", "one_shot"),
        Type("Комикс", "comics"),
    )

    private fun getGenreList() = listOf(
        Genre("Безумие", "90-Dementia"),
        Genre("Боевые искусства", "66-Martial Arts"),
        Genre("В цвете", "70-Color"),
        Genre("Вампиры", "64-Vampire"),
        Genre("Веб", "84-Web"),
        Genre("Военное", "161-Military"),
        Genre("Гарем", "71-Harem"),
        Genre("Героическое фэнтези", "92-Heroic Fantasy"),
        Genre("Демоны", "72-Demons"),
        Genre("Детектив", "46-Mystery"),
        Genre("Дзёсей", "87-Josei"),
        Genre("Драма", "50-Drama"),
        Genre("Ёнкома", "95-Yonkoma"),
        Genre("Игры", "79-Game"),
        Genre("Исекай", "89-Isekai"),
        Genre("Исторический", "69-Historical"),
        Genre("Комедия", "49-Comedy"),
        Genre("Космос", "85-Space"),
        Genre("ЛитRPG", "77-LitRPG"),
        Genre("Магия", "58-Magic"),
        Genre("Меха", "83-Mecha"),
        Genre("Мистика", "61-Mystic"),
        Genre("Музыка", "78-Music"),
        Genre("Научная фантастика", "96-Sci-Fi"),
        Genre("Пародия", "86-Parody"),
        Genre("Повседневность", "54-Slice of Life"),
        Genre("Полиция", "212-Police"),
        Genre("Постапокалиптика", "93-Post Apocalyptic"),
        Genre("Приключения", "68-Adventure"),
        Genre("Психологическое", "67-Psychological"),
        Genre("Романтика", "62-Romance"),
        Genre("Самураи", "88-Samurai"),
        Genre("Сверхъестественное", "48-Supernatural"),
        Genre("Сёдзе", "63-Shoujo"),
        Genre("Сейнен", "52-Seinen"),
        Genre("Сёнен", "47-Shounen"),
        Genre("Спорт", "76-Sports"),
        Genre("Супер сила", "82-Super Power"),
        Genre("Трагедия", "91-Tragedy"),
        Genre("Триллер", "81-Thriller"),
        Genre("Ужасы", "80-Horror"),
        Genre("Фантастика", "53-Fiction"),
        Genre("Фэнтези", "57-Fantasy"),
        Genre("Хентай", "59-Hentai"),
        Genre("Школа", "60-School"),
        Genre("Экшен", "56-Action"),
        Genre("Этти", "51-Ecchi"),
    )

    private var isEng: String? = preferences.getString(LANGUAGE_PREF, "eng")

    override fun setupPreferenceScreen(screen: androidx.preference.PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = LANGUAGE_PREF
            title = "Выбор языка на обложке"
            entries = arrayOf("Английский", "Русский")
            entryValues = arrayOf("eng", "rus")
            summary = "%s"
            setDefaultValue("eng")
            setOnPreferenceChangeListener { _, newValue ->
                val warning = "Если язык обложки не изменился очистите базу данных в приложении (Настройки -> Дополнительно -> Очистить базу данных)"
                Toast.makeText(screen.context, warning, Toast.LENGTH_LONG).show()
                true
            }
        }.let(screen::addPreference)
        EditTextPreference(screen.context).apply {
            key = DOMAIN_PREF
            title = DOMAIN_TITLE
            summary = baseUrl + "\n\nПо умолчанию: $DOMAIN_DEFAULT"
            setDefaultValue(DOMAIN_DEFAULT)
            setOnPreferenceChangeListener { _, newValue ->
                if (!newValue.toString().matches(URL_REGEX)) {
                    val warning = "Домен должен содаржать https:// или http://"
                    Toast.makeText(screen.context, warning, Toast.LENGTH_LONG).show()
                    return@setOnPreferenceChangeListener false
                }
                val warning = "Для смены домена необходимо перезапустить приложение с полной остановкой."
                Toast.makeText(screen.context, warning, Toast.LENGTH_LONG).show()
                true
            }
        }.let(screen::addPreference)
    }

    companion object {
        const val PREFIX_SLUG_SEARCH = "slug:"

        private const val LANGUAGE_PREF = "DesuTitleLanguage"

        private const val API_URL = "/api/manga"

        private const val DOMAIN_TITLE = "Домен"
        private const val DEFAULT_DOMAIN_PREF = "default_domain"
        private const val DOMAIN_PREF = "DOMAIN_PREF"

        private val URL_REGEX = Regex("^https?://.+")
        private val PAGE_COUNTER_REGEX = Regex("""Страница\s+(\d+)\s+из\s+(\d+)""")
        private val COVER_REGEX = Regex("""url\(['"]?([^'")]+)""")

        private const val DOMAIN_DEFAULT = "https://desu.uno"
    }
}
