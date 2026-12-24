package eu.kanade.tachiyomi.extension.pt.egotoons

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.rateLimit
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response

class EgoToons : HttpSource() {

    override val name = "Ego Toons"

    override val baseUrl = "https://egotoons.com"

    private val apiUrl = "https://api.egotoons.com"

    override val lang = "pt-BR"

    override val supportsLatest = true

    override val versionId = 3

    override val client = network.client.newBuilder()
        .rateLimit(2)
        .build()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // ============================== Popular ================================
    override fun popularMangaRequest(page: Int): Request = mangaListRequest(page, "populares")

    override fun popularMangaParse(response: Response): MangasPage = searchMangaParse(response)

    // ============================= Latest Updates ==========================
    override fun latestUpdatesRequest(page: Int): Request = mangaListRequest(page, "recentes")

    override fun latestUpdatesParse(response: Response): MangasPage = searchMangaParse(response)

    // =============================== Search ================================
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: "recentes"
        val tags = filters.firstInstanceOrNull<TagFilter>()?.state.orEmpty()
            .filter { it.state }
            .map { it.id }

        return mangaListRequest(page, sort, query, tags)
    }

    private fun mangaListRequest(page: Int, sort: String, query: String = "", tags: List<Int> = emptyList()): Request {
        val url = "$baseUrl/api/obras.js".toHttpUrl().newBuilder()
            .addQueryParameter("pagina", page.toString())
            .addQueryParameter("limite", "24")
            .addQueryParameter("ordenarPor", sort)

        if (query.isNotBlank()) {
            url.addQueryParameter("busca", query)
        }
        if (tags.isNotEmpty()) {
            url.addQueryParameter("tag_ids", tags.joinToString(","))
        }

        return GET(url.build(), headers)
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val result = response.parseAs<EgoToonsMangaListDto>()
        val mangas = result.mangas.map { it.toSManga(baseUrl) }
        return MangasPage(mangas, result.pagination.hasNextPage)
    }

    // ============================== Filters ================================
    override fun getFilterList() = FilterList(
        SortFilter(),
        TagFilter(),
    )

    // ============================ Manga Details ============================
    override fun mangaDetailsRequest(manga: SManga): Request = GET("$baseUrl/api/obras/${getMangaId(manga.url)}", headers)

    override fun mangaDetailsParse(response: Response): SManga = response.parseAs<EgoToonsMangaDetailsDto>().manga.toSManga(baseUrl)

    // ============================== Chapters ===============================
    override fun chapterListRequest(manga: SManga): Request = chapterListRequest(getMangaId(manga.url), 1)

    private fun chapterListRequest(mangaId: String, page: Int): Request {
        val url = "$baseUrl/api/obras/$mangaId/capitulos.js".toHttpUrl().newBuilder()
            .addQueryParameter("pagina", page.toString())
            .addQueryParameter("limite", "1000")
            .addQueryParameter("ordenar", "desc")
            .addQueryParameter("fields", "list")
            .build()

        return GET(url, headers)
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val mangaId = response.request.url.pathSegments[2]
        val firstPage = response.parseAs<EgoToonsChapterListDto>()
        val otherPages = (2..firstPage.pagination.totalPages).flatMap { page ->
            client.newCall(chapterListRequest(mangaId, page)).execute()
                .parseAs<EgoToonsChapterListDto>().chapters
        }

        return (firstPage.chapters + otherPages).map { it.toSChapter(mangaId) }
    }

    // =============================== Pages =================================
    override fun pageListRequest(chapter: SChapter): Request {
        val mangaId = getMangaId(chapter.url)
        val number = getChapterNumber(chapter.url)

        return GET("$baseUrl/api/obras/$mangaId/capitulos/$number/index.js", headers)
    }

    override fun pageListParse(response: Response): List<Page> {
        val segments = response.request.url.pathSegments
        val chapterId = response.parseAs<EgoToonsChapterDetailsDto>().chapter.id

        // The API host only serves the pages with the chapter's reader page as Referer
        val readerUrl = "$baseUrl/obra/${segments[2]}/capitulo/${segments[4]}"
        val readerHeaders = headersBuilder().set("Referer", readerUrl).build()

        val pages = mutableListOf<Page>()
        var offset: Int? = 0
        while (offset != null) {
            val manifestUrl = "$apiUrl/api/leitor/capitulos/$chapterId/manifest?offset=$offset&limit=24"
            val manifest = client.newCall(GET(manifestUrl, readerHeaders)).execute()
                .parseAs<EgoToonsManifestDto>()
            manifest.pages.mapTo(pages) {
                Page(it.index, readerUrl, manifestUrl.toHttpUrl().resolve(it.url)!!.toString())
            }
            offset = manifest.nextOffset
        }

        if (pages.isEmpty()) {
            throw Exception("Lista de páginas vazia. Tente abrir na WebView.")
        }

        return pages
    }

    override fun imageRequest(page: Page): Request = GET(
        page.imageUrl!!,
        headersBuilder().set("Referer", page.url).build(),
    )

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // =============================== Utils =================================

    override fun getMangaUrl(manga: SManga): String {
        val id = getMangaId(manga.url)
        return baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("obra")
            .addPathSegment(id)
            .build()
            .toString()
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val mangaId = getMangaId(chapter.url)
        return baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("obra")
            .addPathSegment(mangaId)
            .addPathSegment("capitulo")
            .addPathSegment(getChapterNumber(chapter.url))
            .build()
            .toString()
    }

    private fun getMangaId(url: String): String {
        val absoluteUrl = if (url.startsWith("http")) {
            url
        } else {
            "$baseUrl/${url.trimStart('/')}"
        }

        val segments = absoluteUrl.toHttpUrl().pathSegments
        val index = segments.indexOfFirst { it == "obra" || it == "manga" }

        return segments[index + 1]
    }

    private fun getChapterNumber(url: String): String = url.trimEnd('/').substringAfterLast('/')
}
