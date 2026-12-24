package eu.kanade.tachiyomi.extension.en.jinmangas

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import okhttp3.FormBody
import okhttp3.Request
import org.jsoup.nodes.Element
import java.io.IOException

class Jinmangas : Madara("Jinmangas", "https://eggplants.net", "en") {
    override val useLoadMoreRequest = LoadMoreStrategy.Always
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

    override fun loadMoreRequest(page: Int, popular: Boolean): Request = super.loadMoreRequest(page, popular).withSiteTemplate()

    override fun searchLoadMoreRequest(page: Int, query: String, filters: FilterList): Request = super.searchLoadMoreRequest(page, query, filters).withSiteTemplate()

    // The site renamed the template folder, the default one returns no items
    private fun Request.withSiteTemplate(): Request {
        val oldBody = body as FormBody
        val newBody = FormBody.Builder().apply {
            for (i in 0 until oldBody.size) {
                val value = oldBody.value(i)
                add(oldBody.name(i), if (oldBody.name(i) == "template") value.replace("madara-core/", "wp-manga/") else value)
            }
        }.build()

        return newBuilder().post(newBody).build()
    }

    // Chapters are stored with the full address, keep the old domain in it so read marks survive the move
    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        url = url.replaceFirst(baseUrl, OLD_URL)
    }

    override fun pageListRequest(chapter: SChapter): Request = GET(chapter.url.replaceFirst(OLD_URL, baseUrl), headers)

    companion object {
        private const val OLD_URL = "https://mangafree.info"
    }
}
