package eu.kanade.tachiyomi.extension.fr.lelscan

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale

class Lelscan : HttpSource() {

    override val name = "Lelscan"
    override val baseUrl = "https://lelscan.net"
    override val lang = "fr"
    override val supportsLatest = true

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    // Popular

    // The home page carries both the whole catalogue and the latest releases.
    override fun popularMangaRequest(page: Int): Request = GET("$baseUrl/", headers)

    override fun popularMangaParse(response: Response): MangasPage = parseCatalogue(response, "")

    private fun parseCatalogue(response: Response, query: String): MangasPage {
        val mangas = response.asJsoup().select("#cat-grid li.cat-item")
            .map { mangaFromSlug(it.attr("data-slug"), it.selectFirst(".cat-name")!!.text()) }
            .filter { it.title.contains(query, ignoreCase = true) }
        return MangasPage(mangas, false)
    }

    // Latest

    override fun latestUpdatesRequest(page: Int): Request = popularMangaRequest(page)

    override fun latestUpdatesParse(response: Response): MangasPage {
        val mangas = response.asJsoup().select("#sorties li.release a").map {
            mangaFromSlug(it.attr("href").trim('/').substringBefore('/'), it.selectFirst(".release-name")!!.text())
        }
        return MangasPage(mangas, false)
    }

    // Search

    // No server-side search: filter the catalog list client-side.
    // The query is encoded as a URL fragment so it is not sent to the server
    // but is still accessible via response.request.url.fragment.

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = GET("$baseUrl/#${query.trim()}", headers)

    override fun searchMangaParse(response: Response): MangasPage = parseCatalogue(response, response.request.url.fragment.orEmpty())

    // Details

    override fun mangaDetailsRequest(manga: SManga): Request = GET("$baseUrl/${slugFromUrl(manga.url)}/", headers)

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        return SManga.create().apply {
            title = document.selectFirst("h1.hero-title")!!.text()
            thumbnail_url = document.selectFirst(".hero-cover img")?.attr("abs:src")
            status = SManga.UNKNOWN
        }
    }

    // Chapters

    override fun chapterListRequest(manga: SManga): Request = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response): List<SChapter> {
        val slug = response.request.url.pathSegments.first()
        return response.asJsoup().select("#chap-list li.chap").map { element ->
            val number = element.attr("data-c")
            SChapter.create().apply {
                url = "/scan-$slug/$number"
                name = "Chapitre $number"
                chapter_number = number.toFloatOrNull() ?: -1f
                date_upload = dateFormat.tryParse(element.selectFirst("time")?.attr("datetime"))
            }
        }
    }

    // Pages

    override fun pageListRequest(chapter: SChapter): Request {
        val (slug, number) = chapter.url.removePrefix("/scan-").split("/")
        return GET("$baseUrl/$slug/chapitre-$number/", headers)
    }

    override fun pageListParse(response: Response): List<Page> {
        // A chapter that is gone redirects to the last one of the manga.
        if (response.priorResponse?.isRedirect == true) {
            throw Exception("Ce chapitre n'est plus disponible sur le site")
        }
        return response.asJsoup()
            .selectFirst("script#reader-data")!!.data()
            .parseAs<ReaderDto>().pages
            .mapIndexed { index, page -> Page(index, imageUrl = baseUrl + page.src) }
    }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // Helpers

    // The site now uses /<slug>/ and /<slug>/chapitre-<number>/. Entries keep the
    // addresses of the old layout so that they still match the ones already saved.
    private fun mangaFromSlug(slug: String, name: String) = SManga.create().apply {
        title = name
        url = when (slug) {
            in LIGNE_PHP_SLUGS -> "/lecture-ligne-$slug.php"
            in EN_LIGNE_PHP_SLUGS -> "/lecture-en-ligne-$slug.php"
            else -> "/lecture-en-ligne-$slug"
        }
        thumbnail_url = "$baseUrl/mangas/$slug/thumb_cover.jpg"
    }

    private fun slugFromUrl(url: String): String = url.substringAfter("ligne-").removeSuffix(".php")

    companion object {
        private val LIGNE_PHP_SLUGS = setOf(
            "assassination-classroom",
            "bleach",
            "d-gray-man",
            "dr-stone",
            "dragon-ball-super",
            "fairy-tail",
            "gintama",
            "hunter-x-hunter",
            "kaiju-no-8",
            "my-hero-academia",
            "naruto",
            "naruto-gaiden",
            "one-punch-man",
            "shingeki-no-kyojin",
            "the-seven-deadly-sins",
            "tokyo-ghoul-re",
            "tokyo-shinobi-squad",
            "toriko",
        )

        private val EN_LIGNE_PHP_SLUGS = setOf(
            "beelzebub",
            "black-clover",
            "boruto",
            "four-knights-of-the-apocalypse",
            "gantz",
            "jujutsu-kaisen",
            "kingdom",
            "magi",
            "soul-eater",
            "the-breaker-new-waves",
            "tokyo-revengers",
        )
    }
}
