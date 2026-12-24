@file:Suppress("SpellCheckingInspection")

package eu.kanade.tachiyomi.extension.tr.trmanga

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class TrManga : HttpSource() {

    override val name = "TrManga"

    override val baseUrl = "https://trmanga.com"

    override val lang = "tr"

    private val dateFormat = SimpleDateFormat("dd MMMM, yy", Locale.ENGLISH)

    override val supportsLatest = true

    // popular
    override fun popularMangaRequest(page: Int) = GET("$baseUrl/webtoon-listesi?sort=views&short_type=DESC&page=$page", headers)

    private fun popularMangaFromElement(element: Element) = SManga.create().apply {
        setUrlWithoutDomain(element.absUrl("href"))
        title = element.selectFirst("span.line-clamp-2")?.text() ?: element.attr("title")
        thumbnail_url = element.selectFirst("img")?.absUrl("src")
    }

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("[data-more-list=wl] > a").map { popularMangaFromElement(it) }
        val hasNextPage = document.selectFirst("a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    // latest
    override fun latestUpdatesRequest(page: Int) = GET("$baseUrl/son-eklenenler?page=$page", headers)

    private fun latestUpdatesFromElement(element: Element): SManga = SManga.create().apply {
        val link = element.selectFirst("h3 a")!!
        setUrlWithoutDomain(link.absUrl("href"))
        title = link.text()
        thumbnail_url = element.selectFirst("img")?.absUrl("src")
    }

    override fun latestUpdatesParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("article:has(h3 a)").map { latestUpdatesFromElement(it) }
        val hasNextPage = document.selectFirst("a[rel=next]") != null
        return MangasPage(mangas, hasNextPage)
    }

    // search
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val filterList = if (filters.isEmpty()) getFilterList() else filters

        val genreFilter = filterList.firstInstance<GenreFilter>()
        val sortFilter = filterList.firstInstance<SortFilter>()
        val shortTypeFilter = filterList.firstInstance<OrderFilter>()
        val statusFilter = filterList.firstInstance<StatusFilter>()

        val status = statusFilter.toUriPart()
        val url = "$baseUrl/webtoon-listesi".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("q", query)
            .addQueryParameter("genre", genreFilter.toUriPart())
            .addQueryParameter("sort", sortFilter.toUriPart())
            .addQueryParameter("short_type", shortTypeFilter.toUriPart())
            .apply {
                if (status == "uptodate") {
                    addQueryParameter("uptodate", "1")
                } else {
                    addQueryParameter("status", status)
                }
            }
            .build()
        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    // filters
    override fun getFilterList() = FilterList(
        SortFilter(),
        OrderFilter(),
        StatusFilter(),
        GenreFilter(),
    )

    // manga details
    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            title = document.selectFirst("h1#wt-title")!!.text()
            author = document.selectFirst("dt:containsOwn(Yazar) + dd")?.text()
            artist = document.selectFirst("dt:containsOwn(Çizer) + dd")?.text() ?: author
            genre = document.select("a.badge[href^=/tur/]").joinToString { it.text() }
            status = document.selectFirst("dt:containsOwn(Durum) + dd")?.text()?.parseStatus() ?: SManga.UNKNOWN
            description = document.selectFirst("#wtiDesc")?.text()
            thumbnail_url = document.selectFirst("meta[property=og:image]")?.attr("abs:content")
        }
    }

    private val statusOngoing = listOf("ongoing", "devam ediyor", "güncel")
    private val statusCompleted = listOf("complete", "tamamlandı", "bitti")

    private fun String.parseStatus(): Int = when (this.lowercase()) {
        in statusOngoing -> SManga.ONGOING
        in statusCompleted -> SManga.COMPLETED
        else -> SManga.UNKNOWN
    }

    // chapter list
    private fun chapterFromElement(element: Element) = SChapter.create().apply {
        val number = element.attr("data-chapter")
        setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
        name = buildString {
            append("Bölüm ", number)
            element.selectFirst(".wt-ch-n")?.text()?.takeIf { it.isNotEmpty() }?.let { append(" - ", it) }
        }
        chapter_number = number.toFloatOrNull() ?: -1f
        val meta = element.selectFirst(".wt-ch-m")
        scanlator = meta?.select("a.fs-chip")?.joinToString { it.text() }?.takeIf { it.isNotEmpty() }
        date_upload = parseChapterDate(meta?.ownText()?.substringBefore("·")?.trim())
    }

    override fun chapterListParse(response: Response): List<SChapter> = response.asJsoup().select("#chapters > li.wt-ch").map { chapterFromElement(it) }

    // Date logic lifted from Madara
    private fun parseChapterDate(date: String?): Long {
        date ?: return 0

        return when {
            " önce" in date -> {
                parseRelativeDate(date)
            }

            else -> dateFormat.tryParse(date)
        }
    }

    private fun parseRelativeDate(date: String): Long {
        val number = NUMBER_REGEX.find(date)?.groupValues?.getOrNull(0)?.toIntOrNull() ?: return 0
        val cal = Calendar.getInstance()

        return when {
            date.contains("yıl") -> cal.apply { add(Calendar.YEAR, -number) }.timeInMillis
            date.contains("ay") -> cal.apply { add(Calendar.MONTH, -number) }.timeInMillis
            date.contains("hafta") -> cal.apply { add(Calendar.WEEK_OF_MONTH, -number) }.timeInMillis
            date.contains("gün") -> cal.apply { add(Calendar.DAY_OF_MONTH, -number) }.timeInMillis
            date.contains("saat") -> cal.apply { add(Calendar.HOUR, -number) }.timeInMillis
            date.contains("dakika") -> cal.apply { add(Calendar.MINUTE, -number) }.timeInMillis
            date.contains("saniye") -> cal.apply { add(Calendar.SECOND, -number) }.timeInMillis
            else -> 0
        }
    }

    // page list
    override fun pageListParse(response: Response): List<Page> {
        // Without a login the site sends 16+ chapters back to the series page
        if (response.request.url.queryParameter("yas") != null) {
            throw Exception("Bu bölüm 16+ içindir. Okumak için WebView üzerinden giriş yapın ve doğum tarihinizi girin")
        }
        val document = response.asJsoup()
        val images = document.select("#images img.reader-img")
        if (images.isEmpty()) {
            if (document.selectFirst("*:containsOwn(Üyelere Özel)") != null) {
                throw Exception("Bu bölüm üyelere özeldir. Okumak için WebView üzerinden giriş yapın")
            }
            throw Exception("Bu bölümde sayfa bulunamadı")
        }
        return images.mapIndexed { i, img ->
            Page(i, imageUrl = img.absUrl("data-src").ifEmpty { img.absUrl("src") })
        }
    }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()

    companion object {
        private val NUMBER_REGEX = """\d+""".toRegex()
    }
}
