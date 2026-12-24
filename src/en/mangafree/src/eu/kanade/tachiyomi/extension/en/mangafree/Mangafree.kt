package eu.kanade.tachiyomi.extension.en.mangafree

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.SChapter
import okhttp3.Request
import org.jsoup.nodes.Element
import java.io.IOException

class Mangafree : Madara("Mangafree", "https://eggplants.net", "en") {
    // The load more request answers with an empty body here, the site has no template with the theme's default name
    override val useLoadMoreRequest = LoadMoreStrategy.Never
    override val useNewChapterEndpoint = true

    // Without the cookie of a first visit the site sends a series page to its home page, which sets that cookie
    override val client = super.client.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (request.isHome() || !response.request.isHome()) return@addInterceptor response

            response.close()
            chain.proceed(request).also {
                if (it.request.isHome()) {
                    it.close()
                    throw IOException("The site sent this page to its home page, try again later")
                }
            }
        }
        .build()

    private fun Request.isHome() = url.encodedPath == "/"

    // Chapters are stored with the full address, keep the old domain in it so read marks survive the move
    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        url = url.replaceFirst(baseUrl, OLD_URL)
    }

    override fun pageListRequest(chapter: SChapter): Request = GET(chapter.url.replaceFirst(OLD_URL, baseUrl), headers)

    companion object {
        private const val OLD_URL = "https://mangafree.info"
    }
}
