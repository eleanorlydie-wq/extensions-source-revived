package eu.kanade.tachiyomi.extension.ar.rocksmanga

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class RocksManga :
    Madara(
        "Rocks Manga",
        "https://rocksmanga.com",
        "ar",
        dateFormat = SimpleDateFormat("MMMM d, yyyy", Locale("ar")),
    ) {

    override fun popularMangaSelector() = ".unit .inner"
    override val popularMangaUrlSelector = ".info a"
    override fun popularMangaNextPageSelector() = "li.page-item:not(.disabled) > a.page-link[rel=next]"

    override fun searchMangaSelector() = popularMangaSelector()
    override fun searchMangaFromElement(element: Element): SManga = popularMangaFromElement(element)

    override val mangaDetailsSelectorTitle = ".info h1"
    override val mangaDetailsSelectorAuthor = "div.meta div:has(.meta-label:contains(المؤلف)) a"
    override val mangaDetailsSelectorArtist = "div.meta div:has(.meta-label:contains(الرسام)) a"
    override val mangaDetailsSelectorStatus = ".info p"
    override val mangaDetailsSelectorDescription = "div.description"
    override val mangaDetailsSelectorThumbnail = ".poster img"
    override val mangaDetailsSelectorGenre = "div.meta div:has(.meta-label:contains(التصنيفات)) a"
    override val altNameSelector = ".info h6"
    override fun chapterListSelector() = "div.list-body ul li.item"
    override fun chapterDateSelector() = "span.chapter-row-meta > span:last-child"
    override val chapterUrlSuffix = ""

    override val useLoadMoreRequest = LoadMoreStrategy.Never
    override val useNewChapterEndpoint = false
    override val filterNonMangaItems = false

    override fun popularMangaRequest(page: Int): Request = browseRequest(page, "sort" to "most_viewed")

    override fun latestUpdatesRequest(page: Int): Request = browseRequest(page)

    override fun searchRequest(page: Int, query: String, filters: FilterList): Request {
        if (query.isNotBlank()) return browseRequest(page, "search" to query)

        val genre = filters.filterIsInstance<GenreFilter>().firstOrNull()?.toUriPart().orEmpty()
        val type = filters.filterIsInstance<TypeFilter>().firstOrNull()?.toUriPart().orEmpty()
        return when {
            genre.isNotEmpty() -> browseRequest(page, "genre" to genre)
            type.isNotEmpty() -> browseRequest(page, "type" to type)
            else -> browseRequest(page)
        }
    }

    private fun browseRequest(page: Int, vararg params: Pair<String, String>): Request {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder()
        if (page > 1) url.addQueryParameter("page", page.toString())
        params.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return GET(url.build(), headers)
    }

    private val typeFilters: Array<Pair<String, String>> = arrayOf(
        "ALL" to "",
        "كوميك" to "comic",
        "مانجا" to "manga",
        "مانها" to "manhua",
        "مانهوا" to "manhwa",
        "ون شوت" to "one-shot",
    )

    private class GenreFilter(vals: Array<Pair<String, String>>) : UriPartFilter("Category", vals)
    private class TypeFilter(vals: Array<Pair<String, String>>) : UriPartFilter("Type", vals)

    override fun parseGenres(document: Document): List<Genre> = document
        .selectFirst("#nav-menu li:contains(التصنيفات) ul")
        ?.select("li a")
        .orEmpty()
        .map { a ->
            Genre(
                a!!.text(),
                a.attr("href")
                    .substringAfter("/manga-genre/")
                    .substringBefore("/"),
            )
        }

    override fun getFilterList(): FilterList {
        launchIO { fetchGenres() }

        return FilterList(
            if (genresList.isNotEmpty()) {
                listOf(
                    Filter.Header("NOTE: Filters are ignored when using text search."),
                    Filter.Header("NOTE: Type and Genre cannot be used together. Genre will take priority."),
                    Filter.Separator(),
                    TypeFilter(typeFilters),
                    GenreFilter(arrayOf(Pair("ALL", "")) + genresList.map { Pair(it.name, it.id) }.toTypedArray()),
                )
            } else {
                listOf(
                    TypeFilter(typeFilters),
                    Filter.Header(intl["genre_missing_warning"]),
                )
            },
        )
    }

    override fun chapterFromElement(element: Element): SChapter {
        val chapter = super.chapterFromElement(element)
        element.selectFirst(".chapter-title-text")?.text()?.let { chapter.name = it }
        chapter.scanlator = element.selectFirst(".chapter-row-uploader")?.text()
        return chapter
    }

    override fun parseChapterDate(date: String?): Long {
        val text = date ?: return 0L
        val number = NUMBER_REGEX.find(text)?.value?.toIntOrNull() ?: 1
        val calendar = Calendar.getInstance()
        when {
            "دقيق" in text || "دقائق" in text -> calendar.add(Calendar.MINUTE, -number)
            "ساع" in text -> calendar.add(Calendar.HOUR, -number)
            "يوم" in text || "أيام" in text -> calendar.add(Calendar.DAY_OF_MONTH, -number)
            "أسبوع" in text || "أسابيع" in text -> calendar.add(Calendar.DAY_OF_MONTH, -number * 7)
            "شهر" in text || "أشهر" in text -> calendar.add(Calendar.MONTH, -number)
            "سنة" in text || "سنوات" in text -> calendar.add(Calendar.YEAR, -number)
            else -> return super.parseChapterDate(text)
        }
        return calendar.timeInMillis
    }

    // Only the first images are rendered; the full list is in the page's Next.js payload.
    override fun pageListParse(document: Document): List<Page> {
        val pages = PAGES_REGEX.find(document.html())?.groupValues?.get(1).orEmpty()
        return PATH_REGEX.findAll(pages).mapIndexed { index, match ->
            val image = match.groupValues[1]
            Page(index, document.location(), if (image.startsWith("/")) "https://api.rocksmanga.com$image" else image)
        }.toList()
    }
}

private val NUMBER_REGEX = Regex("""\d+""")
private val PAGES_REGEX = Regex("""\\"pages\\":\[(.*?)]""")
private val PATH_REGEX = Regex("""\\"((?:/|https?://)[^"\\]+)\\"""")
