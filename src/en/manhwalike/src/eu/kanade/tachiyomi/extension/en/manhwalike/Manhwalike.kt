package eu.kanade.tachiyomi.extension.en.manhwalike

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
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class Manhwalike : HttpSource() {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    override val name = "Manhwalike"

    override val baseUrl = "https://manhwato.com"

    override val lang = "en"

    override val supportsLatest = true

    override val client = network.client.newBuilder()
        .rateLimit(2) { it.host == baseUrlHost }
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("America/New_York")
    }

    // The site changed its addresses with its redesign. Entries keep the old ones, so that saved manga and read chapters still match:
    // /manga-<name> is now /manhwa/<name>, /manga-<name>-chapter-<number>-ch<id> is now /manhwa/<name>/chapter-<number>-ch<id>
    private fun String.toSavedUrl() = toHttpUrl().encodedPath
        .replaceFirst("/manhwa/", "/manga-")
        .replaceFirst("/chapter-", "-chapter-")

    private fun String.toSiteUrl() = baseUrl +
        replace(savedChapterRegex, "$1/$2").replaceFirst("/manga-", "/manhwa/")

    private val savedChapterRegex = Regex("""^(/manga-.+)-(chapter-.+-ch\d+)$""")

    // popular
    override fun popularMangaRequest(page: Int): Request = GET("$baseUrl/top-manga?page=$page", headers)

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        // Page 1 of some lists also carries carousels of the same cards, only the main list has pages
        val mangas = document.select(".mt-updates article.mt-update").mapNotNull { element ->
            val link = element.selectFirst(".mt-update__title a") ?: return@mapNotNull null
            SManga.create().apply {
                title = link.text()
                url = link.absUrl("href").toSavedUrl()
                thumbnail_url = element.selectFirst(".mt-update__cover img")?.absUrl("src")
            }
        }.distinctBy { it.url }
        return MangasPage(mangas, document.selectFirst(".mt-pager a[rel=next]") != null)
    }

    // latest
    override fun latestUpdatesRequest(page: Int): Request = GET("$baseUrl/?page=$page", headers)

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // search
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = baseUrl.toHttpUrl().newBuilder()
        if (query.isNotEmpty()) {
            url.addPathSegment("search").addQueryParameter("q", query)
        } else {
            val genre = filters.firstInstanceOrNull<GenreFilter>()?.toUriPart().orEmpty()
            if (genre.isEmpty()) {
                url.addPathSegment("top-manga")
            } else {
                url.addPathSegment("manhwa-genre").addPathSegment(genre)
            }
        }
        url.addQueryParameter("page", page.toString())
        return GET(url.build(), headers)
    }

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    // details
    override fun getMangaUrl(manga: SManga): String = manga.url.toSiteUrl()

    override fun mangaDetailsRequest(manga: SManga): Request = GET(getMangaUrl(manga), headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            title = document.selectFirst("h1.mt-dhero__title")!!.text()
            author = document.selectFirst("p.mt-dhero__by")?.text()?.removePrefix("by")?.trim()
            status = when {
                document.selectFirst(".mt-dhero__tags .mt-kind--ongoing") != null -> SManga.ONGOING
                document.selectFirst(".mt-dhero__tags .mt-kind--end") != null -> SManga.COMPLETED
                else -> SManga.UNKNOWN
            }
            genre = document.select("ul.mt-dhero__genres a").joinToString { it.text() }
            description = listOfNotNull(
                document.selectFirst(".mt-synopsis .about, .mt-synopsis > p:not(.mt-synopsis__seo)")?.text(),
                document.selectFirst("p.mt-dhero__alt")?.text()?.let { "Alternative names: $it" },
            ).joinToString("\n\n")
            thumbnail_url = document.selectFirst("figure.mt-dhero__cover img")?.absUrl("src")
        }
    }

    // chapters
    override fun chapterListRequest(manga: SManga): Request = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        return document.select("ol.mt-clist li a").map { element ->
            SChapter.create().apply {
                url = element.absUrl("href").toSavedUrl()
                name = element.selectFirst(".mt-clist__name")!!.text()
                date_upload = dateFormat.tryParse(element.selectFirst("time")?.attr("datetime"))
            }
        }
    }

    // pages
    override fun getChapterUrl(chapter: SChapter): String = chapter.url.toSiteUrl()

    override fun pageListRequest(chapter: SChapter): Request = GET(getChapterUrl(chapter), headers)

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        return document.select(".mt-pages figure.mt-page img, .mt-pages .page-chapter img").mapIndexed { i, img ->
            Page(i, imageUrl = img.absUrl("src"))
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // filters
    override fun getFilterList() = FilterList(
        Filter.Header("NOTE: Ignored if using text search!"),
        Filter.Separator(),
        GenreFilter(),
    )
}
