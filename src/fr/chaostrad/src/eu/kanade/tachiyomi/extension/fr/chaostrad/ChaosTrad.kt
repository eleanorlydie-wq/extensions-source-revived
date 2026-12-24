package eu.kanade.tachiyomi.extension.fr.chaostrad

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale

class ChaosTrad : HttpSource() {

    override val name = "ChaosTrad"
    override val baseUrl = "https://chaostrad.fr"
    override val lang = "fr"
    override val supportsLatest = false

    private val dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.FRENCH)

    private fun normalizeSeriesTitle(rawTitle: String): String = rawTitle
        .removePrefix("Chapitre de ")
        .removePrefix("Voir le chapitre ")
        .substringBeforeLast(" #")
        .trim()

    private fun formatChapterName(chapterNumber: Float): String {
        val number = if (chapterNumber >= 0f && chapterNumber % 1f == 0f) {
            chapterNumber.toInt().toString()
        } else if (chapterNumber >= 0f) {
            chapterNumber.toString()
        } else {
            "?"
        }
        return "#$number"
    }

    // ========================= Catalog helper =============================

    /**
     * Builds the series list from the chapter cards of the catalogue page.
     * One-shots grouped in a collection (e.g. the annuals) are listed one by one.
     */
    private fun parseCatalog(response: Response): List<SManga> {
        val document = response.asJsoup()
        return document.select("a.comic-card-link[href^=/comics/]").map { card ->
            SManga.create().apply {
                url = card.attr("href").split("/").take(3).joinToString("/")
                title = normalizeSeriesTitle(card.attr("data-title"))
                thumbnail_url = card.selectFirst("img")?.absUrl("src")
            }
        }.distinctBy { it.url }
    }

    // ============================ Popular =================================

    override fun popularMangaRequest(page: Int): Request = GET("$baseUrl/comics", headers)

    override fun popularMangaParse(response: Response): MangasPage = MangasPage(parseCatalog(response), false)

    // ============================ Latest ==================================

    override fun latestUpdatesRequest(page: Int): Request = popularMangaRequest(page)

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // ============================ Search ==================================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = GET("$baseUrl/comics#$query", headers)

    override fun searchMangaParse(response: Response): MangasPage {
        val query = response.request.url.fragment?.trim().orEmpty()
        val all = parseCatalog(response)
        val results = if (query.isBlank()) all else all.filter { it.title.contains(query, ignoreCase = true) }
        return MangasPage(results, false)
    }

    // ============================ Details =================================

    override fun getMangaUrl(manga: SManga): String = "$baseUrl${manga.url.substringBefore("?")}"

    override fun mangaDetailsRequest(manga: SManga): Request = GET("$baseUrl${manga.url}", headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            // Series list page has <h1>; reader pages have a <title>
            title = normalizeSeriesTitle(
                document.selectFirst("h1")?.text()?.trim()
                    ?: document.selectFirst("title")?.text().orEmpty(),
            )
            description = document.selectFirst(".sl-hero__desc")?.text()
            // Cover: first chapter thumbnail on a series list page, or first page on a reader page
            thumbnail_url = document.selectFirst("a.sl-card img")?.absUrl("src")
                ?: document.selectFirst("img.comic-image")?.absUrl("thumbnail-data")
        }
    }

    // ============================ Chapters ================================

    override fun chapterListRequest(manga: SManga): Request = GET("$baseUrl${manga.url}", headers)

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        val chapterLinks = document.select("a.sl-card")

        // Single chapter series
        if (chapterLinks.isEmpty()) {
            val chapterNum = response.request.url.encodedPath.substringAfterLast("/").toFloatOrNull() ?: 1f
            return listOf(
                SChapter.create().apply {
                    name = formatChapterName(chapterNum)
                    url = response.request.url.encodedPath
                    chapter_number = chapterNum
                },
            )
        }

        // Multi-chapter series: parse chapter cards
        return chapterLinks.map { link ->
            val href = link.attr("href").trim()
            val chapterNum = href.substringAfterLast("/").toFloatOrNull() ?: -1f
            val dateText = link.selectFirst(".sl-card__date")?.text().orEmpty()
            SChapter.create().apply {
                name = formatChapterName(chapterNum)
                url = href
                chapter_number = chapterNum
                date_upload = runCatching { dateFormat.parse(dateText)?.time ?: 0L }.getOrDefault(0L)
            }
        }.sortedByDescending { it.chapter_number }
    }

    // ============================= Pages ==================================

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${chapter.url}"

    override fun pageListRequest(chapter: SChapter): Request = GET("$baseUrl${chapter.url}", headers)

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        return document.select(".page-container[data-src]").mapIndexed { index, page ->
            Page(index, imageUrl = page.absUrl("data-src"))
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()
}
