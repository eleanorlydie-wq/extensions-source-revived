package eu.kanade.tachiyomi.extension.en.drakescans

import eu.kanade.tachiyomi.multisrc.vinetheme.VineTheme
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.rateLimit
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import kotlin.time.Duration.Companion.seconds

class DrakeScans :
    VineTheme(
        "Drake Scans",
        "en",
        "https://drakecomic.net",
    ) {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    // madara -> mangathemesia
    override val versionId = 2

    override val client = super.client.newBuilder()
        .rateLimit(3, 1.seconds) { it.host == baseUrlHost }
        .build()

    // Entries keep the addresses of the site's previous platform, so libraries and downloads stay valid:
    // "/manga/<slug>/" for a series and "/<slug>-chapter-10-5/" for chapter 10.5

    private fun SManga.withStoredUrl() = apply { url = "/manga/${url.substringBeforeLast("#")}/" }

    override fun searchMangaParse(response: Response): MangasPage = super.searchMangaParse(response).apply {
        mangas.forEach { it.withStoredUrl() }
    }

    override fun mangaDetailsParse(response: Response): SManga = super.mangaDetailsParse(response).withStoredUrl()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series/comic/${manga.url.trim('/').substringAfterLast('/')}"

    override fun chapterListParse(response: Response): List<SChapter> = super.chapterListParse(response).onEach {
        val (slug, chapterSlug) = it.url.substringBeforeLast("#").removePrefix("/series/").split("/")
        it.url = "/$slug-${chapterSlug.replace('.', '-')}/"
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, number) = chapterUrlRegex.find(chapter.url)?.destructured
            ?: throw Exception("Refresh the chapter list")
        return "$baseUrl/series/comic/$slug/chapter/${number.replace('-', '.')}"
    }

    companion object {
        private val chapterUrlRegex = Regex("""^/(.+)-chapter-(\d+(?:-\d+)?)/?$""")
    }
}
