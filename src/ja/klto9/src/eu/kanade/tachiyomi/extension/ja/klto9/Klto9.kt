package eu.kanade.tachiyomi.extension.ja.klto9

import android.util.Base64
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

class Klto9 : HttpSource() {

    override val name = "Klto9"

    override val baseUrl = "https://klto9.com"

    override val lang = "ja"

    override val supportsLatest = true

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // ============================== Popular ==============================

    override fun popularMangaRequest(page: Int): Request {
        val url = "$baseUrl/manga-list.html".toHttpUrl().newBuilder()
            .addQueryParameter("listType", "pagination")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", "views")
            .addQueryParameter("sort_type", "DESC")
            .build()
        return GET(url, headers)
    }

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        val mangas = document.select("article.manga-update-card").map { element ->
            val a = element.selectFirst("h3.update-title a")!!

            SManga.create().apply {
                setUrlWithoutDomain(a.absUrl("href"))
                title = a.text()
                thumbnail_url = element.selectFirst("img.update-cover-img")?.coverUrl()
            }
        }
        val hasNextPage = document.selectFirst("a.pagination-btn[title=Next Page]") != null
        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Latest ===============================

    override fun latestUpdatesRequest(page: Int): Request {
        val url = "$baseUrl/manga-list.html".toHttpUrl().newBuilder()
            .addQueryParameter("listType", "pagination")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", "last_update")
            .addQueryParameter("sort_type", "DESC")
            .build()
        return GET(url, headers)
    }

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // ============================== Search ===============================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$baseUrl/manga-list.html".toHttpUrl().newBuilder()
            .addQueryParameter("listType", "pagination")
            .addQueryParameter("page", page.toString())

        if (query.isNotEmpty()) {
            url.addQueryParameter("title", query)
        }

        var hasSort = false

        val genreFilter = filters.firstInstanceOrNull<GenreFilter>()
        genreFilter?.state?.forEach { genre ->
            when (genre.state) {
                Filter.TriState.STATE_INCLUDE -> url.addQueryParameter("include_genres[]", genre.slug)
                Filter.TriState.STATE_EXCLUDE -> url.addQueryParameter("exclude_genres[]", genre.slug)
            }
        }

        val statusFilter = filters.firstInstanceOrNull<StatusFilter>()
        if (statusFilter != null && statusFilter.state != 0) {
            url.addQueryParameter("m_status", STATUS_VALUES[statusFilter.state].second)
        }

        val authorFilter = filters.firstInstanceOrNull<AuthorFilter>()
        if (authorFilter != null && authorFilter.state.isNotEmpty()) {
            url.addQueryParameter("author", authorFilter.state)
        }

        val groupFilter = filters.firstInstanceOrNull<GroupFilter>()
        if (groupFilter != null && groupFilter.state.isNotEmpty()) {
            url.addQueryParameter("group", groupFilter.state)
        }

        val sortFilter = filters.firstInstanceOrNull<SortFilter>()
        if (sortFilter != null && sortFilter.state != null) {
            val selection = sortFilter.state!!
            url.addQueryParameter("sort", SORT_VALUES[selection.index].second)
            url.addQueryParameter("sort_type", if (selection.ascending) "ASC" else "DESC")
            hasSort = true
        }

        if (!hasSort) {
            url.addQueryParameter("sort", "last_update")
            url.addQueryParameter("sort_type", "DESC")
        }

        return GET(url.build(), headers)
    }

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    // ============================== Details ==============================

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()

        return SManga.create().apply {
            title = document.selectFirst("h1.cinema-title")!!.text()
            author = document.creators("/manga-author")
            artist = document.creators("/manga-artist")
            description = buildString {
                val otherNames = document.selectFirst("span.alt-value")?.text().orEmpty()
                if (otherNames.isNotEmpty() && otherNames != PLACEHOLDER) {
                    append("Other Names: ").append(otherNames).append("\n\n")
                }

                val synopsis = document.selectFirst("#synopsis-content")?.wholeText()?.trim()
                if (synopsis != null && synopsis != PLACEHOLDER) {
                    append(synopsis)
                }
            }.trim()
            genre = document.select("a.cinema-genre-pill").map { it.text() }.filter { it != PLACEHOLDER }.joinToString()
            status = when (document.selectFirst("span.poster-status-chip")?.text()?.lowercase()) {
                "ongoing" -> SManga.ONGOING
                "completed" -> SManga.COMPLETED
                "paused" -> SManga.ON_HIATUS
                else -> SManga.UNKNOWN
            }
            thumbnail_url = document.selectFirst("#btn-manga-bookmark")?.absUrl("data-cover")?.ifEmpty { null }
            initialized = true
        }
    }

    // ============================= Chapters ==============================

    override fun chapterListRequest(manga: SManga): Request {
        val slug = manga.url.substringAfter("teap-").substringBefore(".html")
        val lstFilename = "${getRandomString(25)}.lst"
        val url = "$baseUrl/$lstFilename".toHttpUrl().newBuilder()
            .addQueryParameter("manga", slug)
            .build()

        return GET(url, headers)
    }

    override fun chapterListParse(response: Response): List<SChapter> = response.parseAs<List<Dto>>().map { it.toSChapter() }

    override fun getChapterUrl(chapter: SChapter): String {
        val parts = chapter.url.split("#")
        return if (parts.size >= 3) {
            val chapterNum = parts[2].removeSuffix(".0")
            "$baseUrl/zmqs-${parts[1]}-chapter-$chapterNum.html"
        } else {
            baseUrl + chapter.url
        }
    }

    // =============================== Pages ===============================

    override fun pageListRequest(chapter: SChapter): Request {
        val cid = if (chapter.url.contains("#")) {
            chapter.url.substringBefore("#")
        } else {
            val request = GET(baseUrl + chapter.url, headers)
            val document = client.newCall(request).execute().use { it.asJsoup() }

            document.selectFirst("input#chapter")?.attr("value")
                ?: imageLoadRegex.find(document.html())?.groupValues?.get(1)
                ?: throw Exception("Could not find chapter ID (cid) in fallback flow")
        }

        val iogFilename = "${getRandomString(30)}.iog"
        val url = "$baseUrl/$iogFilename".toHttpUrl().newBuilder()
            .addQueryParameter("cid", cid)
            .build()

        return GET(url, headers)
    }

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        return document.select("img").mapIndexed { index, img ->
            val src = (
                img.attr("data-pagespeed-lazy-src").takeIf { it.isNotEmpty() }
                    ?: img.absUrl("src")
                ).trim()
            Page(index, imageUrl = src)
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // ============================== Filters ==============================

    override fun getFilterList() = FilterList(
        GenreFilter(getGenresList()),
        StatusFilter(),
        AuthorFilter(),
        GroupFilter(),
        SortFilter(),
    )

    // ============================= Utilities =============================

    private val coverRegex = Regex("""cover\.php[?,]q?u=([\w-]+)""")
    private val imageLoadRegex = Regex("""load_image\((\d+)""")

    // The list shows small copies: cover.php?u=<address in base64>, or xcover.php,qu=<...>
    // when rewritten by PageSpeed, which also inlines some of them as data: urls.
    private fun Element.coverUrl(): String? {
        val src = absUrl("src")
        val encoded = coverRegex.find(src)?.groupValues?.get(1)
        return when {
            encoded != null -> Base64.decode(encoded, Base64.URL_SAFE).decodeToString()
            src.startsWith("http") -> src
            else -> null
        }
    }

    private fun Document.creators(path: String): String? = select("a.cinema-meta-link[href^=$path]")
        .map { it.text() }
        .filter { it != PLACEHOLDER }
        .joinToString()
        .ifEmpty { null }

    private fun getRandomString(length: Int): String {
        val allowedChars = ('A'..'Z') + ('a'..'z') + ('0'..'9')
        return (1..length)
            .map { allowedChars.random() }
            .joinToString("")
    }

    companion object {
        private const val PLACEHOLDER = "Updating"
    }
}
