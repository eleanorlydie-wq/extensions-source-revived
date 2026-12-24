package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.asObservableSuccess
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.text.Normalizer

class MangasOriginesFr : HttpSource() {

    override val name = "Mangas-Origines.fr"

    override val baseUrl = "https://mangaskai.com"

    override val lang = "fr"

    override val supportsLatest = true

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // ============================= Catalogue ==============================

    // The site loads its whole catalogue at once, then sorts, filters and searches it in the browser
    private fun fetchCatalogue(page: Int, order: Comparator<Entry>, filter: (Entry) -> Boolean = { true }): Observable<MangasPage> = catalogue(page)
        .map { catalogue ->
            val base = catalogue.base.toHttpUrl()
            val entries = catalogue.toEntries()
                // Webnovels have text chapters, which can't be read in the app
                .filter { it.type != "webnovel" && filter(it) }
                .sortedWith(order)

            MangasPage(
                entries.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE).map { it.toSManga(base) },
                entries.size > page * PAGE_SIZE,
            )
        }

    private var lastCatalogue: CatalogueDto? = null

    // Only the first page of a list loads it, the next pages are cut from the same answer
    private fun catalogue(page: Int): Observable<CatalogueDto> = lastCatalogue?.takeIf { page > 1 }?.let { Observable.just(it) }
        ?: client.newCall(GET("$baseUrl/wp/oeuvres", headers))
            .asObservableSuccess()
            .map { response -> response.parseAs<CatalogueDto>().also { lastCatalogue = it } }

    override fun fetchPopularManga(page: Int) = fetchCatalogue(page, SortFilter.POPULAR)

    override fun fetchLatestUpdates(page: Int) = fetchCatalogue(page, SortFilter.RECENT)

    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (query.startsWith("https://")) return fetchMangaFromUrl(query)

        val words = query.toSearchKey().split(' ').filter(String::isNotEmpty)
        val types = filters.firstInstanceOrNull<TypeFilter>()
        val genres = filters.firstInstanceOrNull<GenreFilter>()
        val status = filters.firstInstanceOrNull<StatusFilter>()

        return fetchCatalogue(page, filters.firstInstanceOrNull<SortFilter>()?.comparator ?: SortFilter.RECENT) { entry ->
            types?.matches(entry) != false &&
                genres?.matches(entry) != false &&
                status?.matches(entry) != false &&
                "${entry.title} ${entry.altNames}".toSearchKey().let { key -> words.all { it in key } }
        }
    }

    private fun fetchMangaFromUrl(query: String): Observable<MangasPage> {
        val url = query.toHttpUrl()
        val slug = url.pathSegments.getOrNull(1)
        if (url.host !in SITE_HOSTS || url.pathSegments[0] !in MANGA_PATHS || slug.isNullOrEmpty()) {
            throw Exception("Lien non pris en charge")
        }

        val entry = SManga.create().apply { this.url = "/catalogues/$slug/" }
        return fetchMangaDetails(entry).map { manga ->
            MangasPage(listOf(manga.apply { this.url = entry.url }), false)
        }
    }

    override fun getFilterList() = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        GenreFilter(),
    )

    // =============================== Details ==============================
    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url.slugs()}/"

    override fun mangaDetailsRequest(manga: SManga) = GET("$baseUrl/wp/fiche/${manga.url.slugs()}", headers)

    override fun mangaDetailsParse(response: Response) = response.parseAs<SeriesResponseDto>().series.toSManga(baseUrl.toHttpUrl())

    // ============================== Chapters ==============================
    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = client.newCall(mangaDetailsRequest(manga))
        .asObservableSuccess()
        .map { response ->
            // Libraries hold full addresses on the old domain, a new form would list every chapter as new
            val mangaUrl = "$SAVED_CHAPTER_HOST${manga.url.trimEnd('/')}/"
            response.parseAs<SeriesResponseDto>().series.chapters.map { it.toSChapter(mangaUrl) }
        }

    // =============================== Pages ================================
    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url.slugs()}/"

    override fun pageListRequest(chapter: SChapter) = GET("$baseUrl/wp/chapitre/${chapter.url.slugs()}", headers)

    override fun pageListParse(response: Response): List<Page> = response.parseAs<ReaderDto>()
        .pages
        .mapIndexed { index, page -> Page(index, imageUrl = baseUrl + page.url) }

    // ============================= Utilities ==============================

    // "/catalogues/<manga>/" -> "<manga>", "https://.../catalogues/<manga>/<chapter>/?style=list" -> "<manga>/<chapter>"
    private fun String.slugs() = removePrefix(SAVED_CHAPTER_HOST)
        .substringBefore('?')
        .trim('/')
        .substringAfter('/')

    override fun popularMangaRequest(page: Int): Request = throw UnsupportedOperationException()

    override fun popularMangaParse(response: Response): MangasPage = throw UnsupportedOperationException()

    override fun latestUpdatesRequest(page: Int): Request = throw UnsupportedOperationException()

    override fun latestUpdatesParse(response: Response): MangasPage = throw UnsupportedOperationException()

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = throw UnsupportedOperationException()

    override fun searchMangaParse(response: Response): MangasPage = throw UnsupportedOperationException()

    override fun chapterListParse(response: Response): List<SChapter> = throw UnsupportedOperationException()

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    companion object {
        private const val PAGE_SIZE = 36
        private const val SAVED_CHAPTER_HOST = "https://mangas-origines.fr"
        private val SITE_HOSTS = setOf("mangaskai.com", "mangas-origines.fr")
        private val MANGA_PATHS = setOf("manga", "oeuvre", "catalogues")
    }
}

private val DIACRITICS_REGEX = Regex("""\p{Mn}+""")
private val APOSTROPHES_REGEX = Regex("[’']")

// Same key as the site's search: lowercase, without accents, apostrophes as spaces
fun String.toSearchKey() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD)
    .replace(DIACRITICS_REGEX, "")
    .replace(APOSTROPHES_REGEX, " ")
