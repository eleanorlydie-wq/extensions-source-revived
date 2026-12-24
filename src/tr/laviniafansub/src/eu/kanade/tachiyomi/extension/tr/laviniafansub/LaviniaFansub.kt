package eu.kanade.tachiyomi.extension.tr.laviniafansub

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale

class LaviniaFansub :
    Madara(
        "Lavinia Fansub",
        "https://laviniafansub.my",
        "tr",
        dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.ROOT),
    ) {
    override val useLoadMoreRequest = LoadMoreStrategy.Always

    override val useNewChapterEndpoint = true

    override val chapterUrlSelector = "a:not(:has(img))"

    // Libraries hold full chapter addresses on the old domain, a new form would list every chapter as new
    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        url = url.replaceFirst(baseUrl, SAVED_CHAPTER_HOST)
    }

    // The site changes its domain often, chapters saved by older versions can have any of the former ones
    override fun pageListRequest(chapter: SChapter): Request = GET(baseUrl + chapter.url.replaceFirst(HOST_REGEX, ""), headers)

    override fun pageListParse(document: Document): List<Page> {
        val pageList = super.pageListParse(document)

        if (
            pageList.isEmpty() &&
            document.select(".content-blocked, .login-required").isNotEmpty()
        ) {
            throw Exception("Okumak için WebView üzerinden giriş yapın")
        }
        return pageList
    }

    companion object {
        private const val SAVED_CHAPTER_HOST = "https://laviniafansub.shop"
        private val HOST_REGEX = Regex("^https?://[^/]+")
    }
}
