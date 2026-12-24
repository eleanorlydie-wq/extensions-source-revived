package eu.kanade.tachiyomi.extension.id.komikucom

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import rx.Observable
import java.util.concurrent.ConcurrentHashMap

class KomikuCom : HttpSource() {

    override val name = "Komiku.com"

    override val baseUrl = "https://01.komiku.asia"

    override val lang = "id"

    override val supportsLatest = true

    private val apiUrl = "$baseUrl/api/v2"

    // The page list and the web page of a chapter can only be requested by id
    private class ChapterRef(val comicId: Int, val chapterId: Int, val webPath: String?)

    private val chapterRefs = ConcurrentHashMap<String, ChapterRef>()

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")

    // Popular
    override fun popularMangaRequest(page: Int) = GET("$apiUrl/comics?sort=popular&page=$page", headers)

    override fun popularMangaParse(response: Response): MangasPage {
        val result = response.parseAs<ComicListDto>()

        return MangasPage(result.items.map { it.toSManga() }, result.page < result.totalPages)
    }

    // Latest
    override fun latestUpdatesRequest(page: Int) = GET("$apiUrl/comics?sort=update&page=$page", headers)

    override fun latestUpdatesParse(response: Response) = popularMangaParse(response)

    // Search
    override fun fetchSearchManga(page: Int, query: String, filters: FilterList): Observable<MangasPage> {
        if (!query.startsWith("https://")) return super.fetchSearchManga(page, query, filters)

        val slug = getSlugFromUrl(query) ?: return Observable.just(MangasPage(emptyList(), false))

        return fetchMangaDetails(SManga.create().apply { url = "/manga/$slug/" })
            .map { MangasPage(listOf(it), false) }
    }

    // /manga/{comic slug}/ or /read/id/{comic slug}/{chapter}/
    private fun getSlugFromUrl(query: String): String? {
        val url = query.trim().toHttpUrlOrNull()?.takeIf { it.host == baseUrl.toHttpUrl().host } ?: return null

        return when (url.pathSegments[0]) {
            "manga" -> url.pathSegments.getOrNull(1)
            "read" -> url.pathSegments.getOrNull(2)
            else -> null
        }?.ifEmpty { null }
    }

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = "$apiUrl/comics".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("search", query.trim())
            }
            filters.filterIsInstance<UriFilter>().forEach { it.addToUri(this) }
            addQueryParameter("page", page.toString())
        }.build()

        return GET(url, headers)
    }

    override fun searchMangaParse(response: Response) = popularMangaParse(response)

    override fun getFilterList() = FilterList(
        SortFilter(),
        StatusFilter(),
        TypeFilter(),
        AuthorFilter(),
        GenreFilter(),
    )

    // Details
    override fun getMangaUrl(manga: SManga) = baseUrl + manga.url

    override fun mangaDetailsRequest(manga: SManga) = comicRequest(manga.url.trim('/').substringAfterLast('/'))

    private fun comicRequest(slug: String) = GET("$apiUrl/comics/$slug", headers)

    override fun mangaDetailsParse(response: Response) = response.parseAs<ComicDto>().toSManga()

    // Chapters
    override fun chapterListRequest(manga: SManga) = mangaDetailsRequest(manga)

    override fun chapterListParse(response: Response) = getChapters(response.parseAs())

    private fun getChapters(comic: ComicDto): List<SChapter> = fetch(GET("$apiUrl/comics/${comic.id}/chapters", headers))
        .parseAs<List<ChapterDto>>()
        .map { chapter ->
            chapter.toSChapter(comic.slug).also {
                chapterRefs[it.url] = ChapterRef(comic.id, chapter.id, chapter.getWebPath(comic.slug))
            }
        }

    private fun fetch(request: Request): Response {
        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            response.close()
            throw Exception("HTTP error ${response.code}")
        }
        return response
    }

    // The id is unknown until the chapters or the pages were loaded, open the comic in that case
    override fun getChapterUrl(chapter: SChapter) = baseUrl +
        (chapterRefs[chapter.url]?.webPath ?: "/manga/${chapter.getComicSlug()}/")

    // /{comic slug}-chapter-{number}/
    private fun SChapter.getComicSlug() = url.trim('/').substringBeforeLast("-chapter-")

    // Pages
    override fun pageListRequest(chapter: SChapter): Request {
        if (!chapterRefs.containsKey(chapter.url)) {
            getChapters(fetch(comicRequest(chapter.getComicSlug())).parseAs())
        }
        val ref = chapterRefs[chapter.url]
            ?: throw Exception("Chapter not found, refresh the chapter list")

        return GET("$apiUrl/comics/${ref.comicId}/chapters/id/${ref.chapterId}", headers)
    }

    override fun pageListParse(response: Response): List<Page> = response.parseAs<ChapterPagesDto>().pages
        .mapIndexed { i, page -> Page(i, imageUrl = page.url) }

    override fun imageUrlParse(response: Response) = throw UnsupportedOperationException()
}
