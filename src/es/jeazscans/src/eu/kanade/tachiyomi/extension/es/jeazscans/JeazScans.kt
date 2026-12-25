package eu.kanade.tachiyomi.extension.es.jeazscans

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

class JeazScans : HttpSource() {

    override val name = "Jeaz Scans"

    override val baseUrl = "https://lectorhub.j5z.xyz"

    override val lang = "es"

    override val supportsLatest = true

    override val versionId = 2

    // Covers are on the same host and must not wait for the other requests
    override val client: OkHttpClient = network.client.newBuilder()
        .rateLimit(25, 40.seconds) { it.encodedPath == CHAPTERS_PATH }
        .rateLimit(20, 100.seconds) { it.encodedPath.startsWith("/leer/") }
        .rateLimit(4) { it.encodedPath == LIST_PATH || it.encodedPath.startsWith("/manga") }
        .build()

    private val dateFormat by lazy {
        SimpleDateFormat("dd MMM, yyyy", Locale.US)
    }

    override fun popularMangaRequest(page: Int): Request = listRequest(page) {
        addQueryParameter("orden", "vistas")
    }

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        genres = document.select("input[name='generos[]']").map { it.attr("value") }

        val mangas = document.select("a.directory-card")
            .filterNot { it.selectFirst(".directory-type")?.text() == "novela" }
            .map { element ->
                SManga.create().apply {
                    setUrlWithoutDomain(element.attr("abs:href"))
                    title = element.selectFirst("h3")!!.text()
                    thumbnail_url = element.selectFirst("img")?.attr("abs:src")
                }
            }
        val hasNextPage = document.selectFirst("a[aria-label='Página siguiente']") != null

        return MangasPage(mangas, hasNextPage)
    }

    override fun latestUpdatesRequest(page: Int): Request = listRequest(page) {
        addQueryParameter("orden", "actualizado")
    }

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    private fun listRequest(page: Int, parameters: HttpUrl.Builder.() -> Unit): Request {
        val url = (baseUrl + LIST_PATH).toHttpUrl().newBuilder()
            .apply(parameters)
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url, headers)
    }

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            title = document.selectFirst("h1.blood-title")!!.text()

            description = document.selectFirst("#mangaSynopsis")?.ownText()

            thumbnail_url = document.selectFirst("div.cultivation-panel img")?.attr("abs:src")

            genre = document.select("a[href*='directorio.php?genero=']").joinToString { it.text() }

            val statusText = document.selectFirst("span.status-badge")?.text().orEmpty().lowercase()
            if (statusText.isNotEmpty()) {
                status = when {
                    arrayOf("complet", "finaliz").any { statusText.contains(it) } -> SManga.COMPLETED
                    arrayOf("pausa", "hiat").any { statusText.contains(it) } -> SManga.ON_HIATUS
                    arrayOf("cancel", "aband").any { statusText.contains(it) } -> SManga.CANCELLED
                    arrayOf("cultivo", "curso", "ongoing", "emisión", "emision").any { statusText.contains(it) } -> SManga.ONGOING
                    else -> SManga.UNKNOWN
                }
            }
        }
    }

    // The page holds only the newest chapters, all of them come from the address below, 30 at a time
    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        val slug = document.location().toHttpUrl().pathSegments.last()
        val mangaId = document.selectFirst("[data-manga-id]")!!.attr("data-manga-id")
        val total = document.selectFirst("#totalCaps")!!.text().toInt()

        return (0 until total step CHAPTERS_PER_REQUEST).chunked(4).flatMap { offsets ->
            runBlocking {
                offsets.map { offset ->
                    async(Dispatchers.IO) {
                        client.newCall(chaptersRequest(mangaId, offset, document.location())).execute().use {
                            if (!it.isSuccessful) throw Exception("HTTP error ${it.code}")
                            it.parseAs<ChaptersResponse>().chapters
                        }
                    }
                }.awaitAll().flatten()
            }
        }.map { chapter ->
            SChapter.create().apply {
                // Same form as the links of the site, "5" and "186.5"
                url = "/leer/$slug/capitulo-${chapter.number}"
                val title = chapter.title.ifEmpty { "Capítulo ${chapter.number}" }
                name = if (chapter.isLocked) "\uD83D\uDD12 $title" else title
                chapter_number = chapter.number.toFloat()
                date_upload = parseChapterDate(chapter.publishedAt)
            }
        }.distinctBy { it.url }
    }

    private fun chaptersRequest(mangaId: String, offset: Int, referer: String): Request {
        val url = (baseUrl + CHAPTERS_PATH).toHttpUrl().newBuilder()
            .addQueryParameter("manga_id", mangaId)
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", CHAPTERS_PER_REQUEST.toString())
            .addQueryParameter("orden", "desc")
            .build()
        return GET(url, headers.newBuilder().set("Referer", referer).build())
    }

    private fun parseChapterDate(date: String?): Long {
        if (date.isNullOrEmpty()) return 0L
        val lowercaseDate = date.lowercase()
        return when {
            lowercaseDate.contains("hace") -> {
                val number = NUMBER_REGEX.find(lowercaseDate)?.value?.toIntOrNull() ?: 1 // "Hace un mes"
                val cal = Calendar.getInstance()
                when {
                    lowercaseDate.contains("segundo") -> cal.apply { add(Calendar.SECOND, -number) }.timeInMillis
                    lowercaseDate.contains("minuto") -> cal.apply { add(Calendar.MINUTE, -number) }.timeInMillis
                    lowercaseDate.contains("hora") -> cal.apply { add(Calendar.HOUR, -number) }.timeInMillis
                    lowercaseDate.contains("día") || lowercaseDate.contains("dia") -> cal.apply { add(Calendar.DAY_OF_MONTH, -number) }.timeInMillis
                    lowercaseDate.contains("semana") -> cal.apply { add(Calendar.WEEK_OF_YEAR, -number) }.timeInMillis
                    lowercaseDate.contains("mes") -> cal.apply { add(Calendar.MONTH, -number) }.timeInMillis
                    lowercaseDate.contains("año") -> cal.apply { add(Calendar.YEAR, -number) }.timeInMillis
                    else -> 0L
                }
            }
            lowercaseDate.contains("ayer") -> {
                Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
            }
            lowercaseDate.contains("hoy") -> {
                Calendar.getInstance().timeInMillis
            }
            else -> dateFormat.tryParse(date)
        }
    }

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        val images = document.select("img.reader-page-image")

        if (images.isEmpty()) throw Exception("Capítulo bloqueado: inicia sesión o desbloquéalo en WebView")
        if (images.any { it.attr("data-src").isEmpty() }) {
            throw Exception("El sitio solo muestra este capítulo en su propio lector: ábrelo en WebView")
        }

        return images.mapIndexed { index, element -> Page(index, imageUrl = element.attr("abs:data-src")) }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = listRequest(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.firstInstanceOrNull<TypeFilter>()?.toUriPart()?.takeIf(String::isNotEmpty)?.let { addQueryParameter("tipo", it) }
        filters.firstInstanceOrNull<StatusFilter>()?.toUriPart()?.takeIf(String::isNotEmpty)?.let { addQueryParameter("estado", it) }
        filters.firstInstanceOrNull<GenreFilter>()?.state?.filter { it.state }?.forEach { addQueryParameter("generos[]", it.name) }
        filters.firstInstanceOrNull<SortFilter>()?.toUriPart()?.let { addQueryParameter("orden", it) }
    }

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    // Every list page of the site brings its genres along
    @Volatile
    private var genres: List<String> = emptyList()

    override fun getFilterList(): FilterList = FilterList(
        listOf(SortFilter(), TypeFilter(), StatusFilter()) +
            if (genres.isEmpty()) {
                listOf(Filter.Header("Presione 'Restablecer' para mostrar los géneros"))
            } else {
                listOf(GenreFilter(genres))
            },
    )

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    companion object {
        private const val LIST_PATH = "/directorio.php"
        private const val CHAPTERS_PATH = "/api_capitulos_manga.php"
        private const val CHAPTERS_PER_REQUEST = 30
        private val NUMBER_REGEX = Regex("""\d+""")
    }
}
