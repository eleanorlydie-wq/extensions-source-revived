package eu.kanade.tachiyomi.extension.fr.lesporoiniens

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Filter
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
import java.util.concurrent.ConcurrentHashMap

class LesPoroiniens : HttpSource() {

    override val name = "Les Poroiniens"

    override val baseUrl = "https://lesporoiniens.org"

    override val lang = "fr"

    override val supportsLatest = true

    private val apiUrl = "https://api.lesporoiniens.org"

    // Slug made from the title (used in the saved addresses) to the slug of the site
    private val siteSlugs = ConcurrentHashMap<String, String>()

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    // Popular
    override fun popularMangaRequest(page: Int): Request = worksRequest(page, "popular")

    override fun popularMangaParse(response: Response): MangasPage {
        val works = response.parseWorks()
        return MangasPage(works.items.map { it.toSManga() }, works.hasNextPage)
    }

    // Latest
    override fun latestUpdatesRequest(page: Int): Request = worksRequest(page, "latest")

    override fun latestUpdatesParse(response: Response): MangasPage = popularMangaParse(response)

    // Search
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request = worksRequest(
        page,
        filters.firstInstanceOrNull<SortFilter>()?.selected ?: "latest",
        query.trim(),
        filters.firstInstanceOrNull<StatusFilter>()?.selected.orEmpty(),
    )

    override fun searchMangaParse(response: Response): MangasPage = popularMangaParse(response)

    private fun worksRequest(page: Int, sort: String, query: String = "", status: String = ""): Request {
        val url = "$apiUrl/works".toHttpUrl().newBuilder().apply {
            addQueryParameter("type", "manga")
            addQueryParameter("sort", sort)
            addQueryParameter("page", page.toString())
            if (query.isNotEmpty()) addQueryParameter("q", query)
            if (status.isNotEmpty()) addQueryParameter("status", status)
        }.build()
        return GET(url, headers)
    }

    private fun Response.parseWorks(): WorksDto = parseAs<WorksDto>().also { works ->
        works.items.forEach { siteSlugs[toSlug(it.title)] = it.slug }
    }

    // Details
    override fun getMangaUrl(manga: SManga): String = "$baseUrl/oeuvres/${knownSlug(manga.url.savedSlug())}"

    override fun mangaDetailsRequest(manga: SManga): Request = GET("$apiUrl/works/${findSlug(manga.url.savedSlug())}", headers)

    override fun mangaDetailsParse(response: Response): SManga = response.parseAs<WorkDto>().toSManga()

    // Chapters
    override fun chapterListRequest(manga: SManga): Request {
        val savedSlug = manga.url.savedSlug()
        return GET("$apiUrl/works/${findSlug(savedSlug)}/chapters?order=asc#$savedSlug", headers)
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val savedSlug = response.request.url.fragment!!
        val groups = response.parseAs<ChapterGroupsDto>().groups
        val isOneShot = groups.sumOf { it.chapters.size } == 1

        val chapters = groups
            .flatMap { group ->
                group.chapters
                    .filterNot { it.locked }
                    .map { it.toSChapter(savedSlug, group.volume, isOneShot) }
            }

        if (chapters.isEmpty() && groups.any { it.chapters.isNotEmpty() }) {
            throw Exception("Tous les chapitres sont verrouillés sur le site")
        }

        return chapters.sortedByDescending { it.chapter_number }
    }

    // Pages
    override fun getChapterUrl(chapter: SChapter): String {
        val slug = knownSlug(chapter.url.savedSlug())
        return "$baseUrl/oeuvres/$slug/chapitre/${chapter.url.trim('/').substringAfter('/')}"
    }

    override fun pageListRequest(chapter: SChapter): Request {
        val number = chapter.url.trim('/').substringAfter('/')
        val url = if (number.startsWith(CHAPTER_ID_PREFIX)) {
            "$apiUrl/chapters/${number.removePrefix(CHAPTER_ID_PREFIX)}"
        } else {
            "$apiUrl/works/${findSlug(chapter.url.savedSlug())}/chapters/$number"
        }
        return GET(url, headers)
    }

    override fun pageListParse(response: Response): List<Page> = response.parseAs<PagesDto>().pages
        .mapIndexed { index, imageUrl -> Page(index, imageUrl = imageUrl) }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    private fun String.savedSlug() = trim('/').substringBefore('/')

    private fun knownSlug(savedSlug: String) = siteSlugs[savedSlug] ?: savedSlug.replace('-', '_')

    // The slug of the site cannot always be guessed from the title, so it is looked up in the catalogue
    private fun findSlug(savedSlug: String): String {
        var page = 1
        while (!siteSlugs.containsKey(savedSlug)) {
            val works = client.newCall(popularMangaRequest(page++)).execute().parseWorks()
            if (!works.hasNextPage) break
        }
        return siteSlugs.getOrPut(savedSlug) { savedSlug.replace('-', '_') }
    }

    // Filters
    override fun getFilterList() = FilterList(SortFilter(), StatusFilter())

    private open class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
        val selected get() = options[state].second
    }

    private class SortFilter :
        SelectFilter(
            "Trier par",
            listOf(
                "Dernières sorties" to "latest",
                "Populaires" to "popular",
                "Cette semaine" to "weekly",
                "Mieux notées" to "rating",
                "Titre" to "title",
            ),
        )

    private class StatusFilter :
        SelectFilter(
            "Statut",
            listOf(
                "Tous les statuts" to "",
                "En cours" to "en_cours",
                "En pause" to "en_pause",
                "Terminé" to "termine",
            ),
        )
}
