package eu.kanade.tachiyomi.extension.tr.adonisfansub

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class AdonisFansub :
    MangaThemesia(
        "Adonis Fansub",
        "https://manga.adonisfansub.com",
        "tr",
        dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        },
    ) {

    // Search
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        // The series list has no text search, only the general search of the site has
        if (query.isNotBlank()) {
            val url = "$baseUrl/".toHttpUrl().newBuilder()
                .addQueryParameter("s", query.trim())
                .apply { if (page > 1) addQueryParameter("paged", page.toString()) }
                .build()

            return GET(url, headers)
        }

        return super.searchMangaRequest(page, query, filters)
    }

    override fun searchMangaSelector() = "article.am-poster:has(.am-poster__title a)"

    override fun searchMangaFromElement(element: Element) = SManga.create().apply {
        val link = element.selectFirst(".am-poster__title a")!!
        setUrlWithoutDomain(link.absUrl("href"))
        title = link.text()
        thumbnail_url = element.selectFirst(".am-poster__media img")?.imgAttr()
    }

    override fun searchMangaNextPageSelector() = "nav.am-pagination .next"

    // Filters
    override val statusOptions = arrayOf(
        "Tümü" to "",
        "Devam Ediyor" to "Ongoing",
        "Tamamlandı" to "Completed",
        "Ara Verdi" to "Hiatus",
        "Bırakıldı" to "Dropped",
    )

    override val typeFilterOptions = arrayOf(
        "Tümü" to "",
        "Manga" to "Manga",
        "Manhwa" to "Manhwa",
        "Manhua" to "Manhua",
        "Comic" to "Comic",
        "Novel" to "Novel",
    )

    override fun parseGenres(document: Document) = document.select("label.am-gchip").map {
        GenreData(
            it.selectFirst(".am-gchip__name")!!.text(),
            it.selectFirst("input")!!.attr("value"),
        )
    }.ifEmpty { null }

    override fun getFilterList() = FilterList(
        Filter.Header("Metin aramasında filtreler kullanılmaz"),
        StatusFilter(intl["status_filter_title"], statusOptions),
        TypeFilter(intl["type_filter_title"], typeFilterOptions),
        OrderByFilter(intl["order_by_filter_title"], orderByFilterOptions),
        if (genrelist.isNullOrEmpty()) {
            Filter.Header(intl["genre_missing_warning"])
        } else {
            GenreListFilter(intl["genre_filter_title"], getGenreList())
        },
    )

    // Details
    override val seriesDetailsSelector = "article.am-series"
    override val seriesTitleSelector = "h1.am-series__title"
    override val seriesArtistSelector = ".am-info-tile:has(dt:contains(Çizer)) dd a"
    override val seriesAuthorSelector = ".am-info-tile:has(dt:contains(Yazar)) dd a"
    override val seriesDescriptionSelector = "div.am-synopsis__body"
    override val seriesAltNameSelector = "p.am-series__alt-text"
    override val seriesGenreSelector = ".am-series__genres a"
    override val seriesTypeSelector = ".am-series__cover .am-type-badge"
    override val seriesStatusSelector = ".am-status-indicator"
    override val seriesThumbnailSelector = ".am-series__cover img"

    override fun String?.parseStatus() = when (this) {
        "Devam Ediyor" -> SManga.ONGOING
        "Tamamlandı" -> SManga.COMPLETED
        "Ara Verdi" -> SManga.ON_HIATUS
        "Bırakıldı" -> SManga.CANCELLED
        else -> SManga.UNKNOWN
    }

    // Chapters
    override fun chapterListSelector() = "li.am-chapter-row"

    override fun chapterFromElement(element: Element) = SChapter.create().apply {
        setUrlWithoutDomain(element.selectFirst("a.am-chapter-row__link")!!.absUrl("href"))
        name = element.selectFirst(".am-chapter-row__main")!!.text()
        date_upload = element.selectFirst("time")?.attr("datetime").parseChapterDate()
    }

    // Pages
    override val pageSelector = "div.am-pages figure.am-page img"

    // Covers are shown through a resizing service, with the original address next to it
    override fun Element.imgAttr(): String = absUrl("data-am-fallback").ifEmpty { absUrl("src") }
}
