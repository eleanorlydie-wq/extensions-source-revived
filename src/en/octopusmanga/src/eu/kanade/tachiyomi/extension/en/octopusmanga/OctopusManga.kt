package eu.kanade.tachiyomi.extension.en.octopusmanga

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.FormBody
import okhttp3.Request

class OctopusManga : Madara("OctopusManga", "https://octopusmanga.com", "en") {
    override val useLoadMoreRequest = LoadMoreStrategy.Always
    override val useNewChapterEndpoint = true

    override fun loadMoreRequest(page: Int, popular: Boolean): Request = super.loadMoreRequest(page, popular).withSiteTemplate()

    override fun searchLoadMoreRequest(page: Int, query: String, filters: FilterList): Request = super.searchLoadMoreRequest(page, query, filters).withSiteTemplate()

    // The site renamed the template folder, the default one returns an empty body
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
}
