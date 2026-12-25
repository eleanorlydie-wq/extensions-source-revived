package eu.kanade.tachiyomi.extension.es.emperorscan

import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.lib.randomua.addRandomUAPreference
import keiyoushi.lib.randomua.setRandomUserAgent
import keiyoushi.network.rateLimit
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Duration.Companion.seconds

class EmperorScan :
    Madara(
        "Emperor Scan",
        "https://imperiomanhwa.com",
        "es",
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") },
    ),
    ConfigurableSource {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    override val client = super.client.newBuilder()
        // The site answers 429 to about 50 pages in a minute. Covers are on the same host and must not wait.
        .rateLimit(8, 10.seconds) { it.host == baseUrlHost && !it.encodedPath.startsWith("/img/") }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .setRandomUserAgent()

    override fun getMangaUrl(manga: SManga) = "$baseUrl${manga.url}"

    // The site is no Madara site any more: each page carries its data as JSON.
    private inline fun <reified T> Document.pageData(): PageData<T> = selectFirst("script[data-page=app]")!!.data().parseAs()

    // Lists

    private fun libraryRequest(page: Int, vararg params: Pair<String, String>): Request {
        val url = "$baseUrl/manga/${searchPage(page)}".toHttpUrl().newBuilder()
        params.forEach { (name, value) -> if (value.isNotEmpty()) url.addQueryParameter(name, value) }
        return GET(url.build(), headers)
    }

    private fun parseList(response: Response): MangasPage {
        val props = response.asJsoup().pageData<ListProps>().props
        return MangasPage(props.series.map { it.toSManga() }, props.pagination.next != null)
    }

    override fun popularMangaRequest(page: Int) = libraryRequest(page, "orden" to "vistas")

    override fun popularMangaParse(response: Response) = parseList(response)

    override fun latestUpdatesRequest(page: Int) = libraryRequest(page)

    override fun latestUpdatesParse(response: Response) = parseList(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        if (query.isBlank()) {
            return libraryRequest(page, *filters.filterIsInstance<ParamFilter>().map { it.param to it.toUriPart() }.toTypedArray())
        }
        val url = "$baseUrl/buscar/".toHttpUrl().newBuilder().addQueryParameter("q", query.trim())
        if (page > 1) url.addQueryParameter("page", page.toString())
        return GET(url.build(), headers)
    }

    override fun searchMangaParse(response: Response) = parseList(response)

    // Filters

    override fun genresRequest() = GET("$baseUrl/", headers)

    override fun parseGenres(document: Document) = document.pageData<HomeProps>().props.genres.map { Genre(it.name, it.slug) }

    private class ParamFilter(title: String, val param: String, options: List<Pair<String, String>>) : UriPartFilter(title, options.toTypedArray())

    override fun getFilterList(): FilterList {
        launchIO { fetchGenres() }

        return FilterList(
            Filter.Header("El sitio ignora los filtros al buscar por texto"),
            ParamFilter("Ordenar por", "orden", SORTS),
            ParamFilter("Tipo", "tipo", TYPES),
            ParamFilter("Estado", "estado", STATUSES),
            if (genresList.isEmpty()) {
                Filter.Header(intl["genre_missing_warning"])
            } else {
                ParamFilter(intl["genre_filter_title"], "genero", listOf("Todos" to "") + genresList.map { it.name to it.id })
            },
        )
    }

    // Details

    override fun mangaDetailsParse(document: Document) = document.pageData<SeriesProps>().props.series.toSManga(altName)

    override fun relatedMangaListParse(response: Response) = emptyList<SManga>()

    // Chapters

    override fun chapterListParse(response: Response): List<SChapter> {
        val props = response.asJsoup().pageData<SeriesProps>().props
        // The page has the newest chapters with their exact dates, the full list only dates without a year.
        val newest = props.chapters.associateBy { it.slug }
        val chapters = if (props.pagination.last > 1) {
            val fullList = client.newCall(GET("$baseUrl${props.series.url}capitulos.json", xhrHeaders)).execute()
            if (!fullList.isSuccessful) {
                fullList.close()
                throw Exception("El sitio no entregó la lista de capítulos (HTTP ${fullList.code}): inténtalo más tarde")
            }
            fullList.parseAs<ChapterListDto>().items.map { newest[it.slug] ?: it }
        } else {
            props.chapters
        }

        var above = System.currentTimeMillis()
        return chapters.map { chapter ->
            val date = dateFormat.tryParse(chapter.publishedAt).takeIf { it != 0L } ?: dateBelow(above, chapter.publishedLabel)
            if (date != 0L) above = date
            SChapter.create().apply {
                url = "$OLD_URL${props.series.url}${chapter.slug}/$chapterUrlSuffix"
                name = if (chapter.locked) "🔒 ${chapter.label}" else chapter.label
                date_upload = date
            }
        }
    }

    /** The newest date that fits [label] ("4 feb.") and is not more than two months after the chapter [above] it. */
    private fun dateBelow(above: Long, label: String?): Long {
        val (day, monthName) = label?.let(DATE_LABEL::find)?.destructured ?: return 0L
        val month = MONTHS.indexOf(monthName.lowercase()).takeIf { it >= 0 } ?: return 0L
        val limit = above + 62 * 24 * 60 * 60 * 1000L
        val date = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = limit
            val year = get(Calendar.YEAR)
            clear()
            set(year, month, day.toInt())
            if (timeInMillis > limit) set(year - 1, month, day.toInt())
        }
        return date.timeInMillis
    }

    // Saved chapters have the address of the old domain, so new ones get it as well.
    override fun pageListRequest(chapter: SChapter) = GET(chapter.url.replace(OLD_URL, baseUrl).removeSuffix(chapterUrlSuffix), headers)

    override fun getChapterUrl(chapter: SChapter) = pageListRequest(chapter).url.toString()

    // Pages

    override fun pageListParse(document: Document): List<Page> {
        val data = document.pageData<JsonElement>()
        if (data.component == "Reader/Locked") {
            throw Exception("Capítulo bloqueado: inicia sesión o desbloquéalo en WebView")
        }
        val reader = data.props.parseAs<ReaderProps>()
        // Of most chapters the site gives only the first page openly, the rest is encrypted for its own reader.
        if (reader.dims.isNotEmpty() || reader.pages.isEmpty()) {
            throw Exception("El sitio solo muestra este capítulo en su propio lector: ábrelo en WebView")
        }
        return reader.pages.mapIndexed { index, page -> Page(index, document.location(), page.url) }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        screen.addRandomUAPreference()
    }

    companion object {
        private const val OLD_URL = "https://imperiomanhua.com"

        private val DATE_LABEL = Regex("""(\d{1,2}) (\p{L}{3})""")
        private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

        private val SORTS = listOf(
            "Recientes" to "",
            "Nuevas" to "nuevas",
            "Más vistas" to "vistas",
            "Mejor valoradas" to "valoradas",
            "Más seguidas" to "seguidas",
            "Más capítulos" to "capitulos",
            "Alfabético" to "alfabetico",
        )
        private val TYPES = listOf(
            "Todos" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Webtoon" to "webtoon",
        )
        private val STATUSES = listOf(
            "Todos" to "",
            "En curso" to "ongoing",
            "Completado" to "completed",
            "En pausa" to "hiatus",
            "Cancelado" to "cancelled",
        )
    }
}
