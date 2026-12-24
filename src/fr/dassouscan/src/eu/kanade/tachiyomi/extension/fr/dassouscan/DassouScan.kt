package eu.kanade.tachiyomi.extension.fr.dassouscan

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class DassouScan : HttpSource() {

    override val name = "Dassou Scan"
    override val baseUrl = "https://dassouscan.com"
    override val lang = "fr"
    override val supportsLatest = true
    override val versionId = 2

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    // ============================== Popular ==============================

    override fun popularMangaRequest(page: Int): Request = catalogueRequest(page, "tri", "popular")

    private fun catalogueRequest(page: Int, key: String, value: String): Request {
        val url = "$baseUrl/catalogue".toHttpUrl().newBuilder().apply {
            addQueryParameter(key, value)
            if (page > 1) {
                addQueryParameter("page", page.toString())
            }
        }.build()

        return GET(url, headers)
    }

    override fun popularMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()

        val mangas = document.select("article.ap-rel").map { element ->
            SManga.create().apply {
                val link = element.selectFirst("a.ap-rel__title")!!
                title = link.text().takeIf { it.isNotEmpty() } ?: throw Exception("Title is empty")
                setUrlWithoutDomain(link.absUrl("href"))
                thumbnail_url = element.selectFirst("img.dsc-cover-img")?.absUrl("src")
            }
        }

        val hasNextPage = document.selectFirst("a.dsc-cat__pager-btn[href]:contains(Suivant)") != null

        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Latest ===============================

    override fun latestUpdatesRequest(page: Int): Request = catalogueRequest(page, "tri", "latest")

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // ============================== Search ===============================

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = catalogueRequest(page, "q", query)

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    // ============================== Details ==============================

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()

        return SManga.create().apply {
            title = document.selectFirst("h1")?.text()?.takeIf { it.isNotEmpty() } ?: throw Exception("Manga title is missing")
            author = document.selectFirst(".dsc-mf__meta dt:contains(Auteur) + dd")?.text()
            artist = document.selectFirst(".dsc-mf__meta dt:contains(Artiste) + dd")?.text()
            description = document.selectFirst(".dsc-mf__synopsis-text")?.text()
            genre = document.select(".dsc-mf__tags a.dsc-mf__tag").joinToString { it.text() }
            status = when (document.selectFirst(".dsc-mf__status")?.text()) {
                "En cours" -> SManga.ONGOING
                "Terminé" -> SManga.COMPLETED
                "En pause" -> SManga.ON_HIATUS
                "Annulé" -> SManga.CANCELLED
                else -> SManga.UNKNOWN
            }
            thumbnail_url = document.selectFirst(".dsc-mf__cover img")?.absUrl("src")
        }
    }

    // ============================= Chapters ==============================

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        // The site lists the oldest chapter first; locked chapters need a paid account.
        return document.select("div.dsc-manga-chapter-block:not(.chapter--locked, :has(a[href*=/inscription/]))").map { element ->
            SChapter.create().apply {
                val link = element.selectFirst("a.dsc-manga-chapter-block__title-link")!!

                setUrlWithoutDomain(link.absUrl("href"))
                name = element.selectFirst(".chapter-title")?.ownText() ?: link.text()

                date_upload = dateFormat.tryParse(element.selectFirst("time.chapter-info")?.attr("datetime"))
            }
        }.reversed()
    }

    // =============================== Pages ===============================

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()

        return document.select("#dsc-chapter-reader-content .dsc-chapter-strip-img").mapIndexed { i, img ->
            val url = img.attr("abs:data-src").ifEmpty { img.attr("abs:src") }
            Page(i, imageUrl = url)
        }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()
}
