package eu.kanade.tachiyomi.extension.pt.fleurblanche

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.SChapter
import keiyoushi.network.rateLimit
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

class FleurBlanche :
    Madara(
        "Fleur Blanche",
        "https://squadxfbs.com",
        "pt-BR",
        SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")),
    ) {

    override val client = super.client.newBuilder()
        .addInterceptor(::authWarningIntercept)
        .rateLimit(1, 2.seconds)
        .build()

    override val useNewChapterEndpoint = true

    // Some titles have a badge link in front of the real one
    override val popularMangaUrlSelector = "div.post-title a:not(:has(.manga-title-badges))"

    override val searchMangaUrlSelector = popularMangaUrlSelector

    override val mangaDetailsSelectorDescription = "div.manga-summary"

    override val mangaDetailsSelectorStatus = "div.post-content_item:contains(Status) > div.summary-content"

    // Chapters are stored with the full address, keep the old domain in it so read marks survive the move
    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        url = url.replaceFirst(baseUrl, OLD_URL)
    }

    override fun pageListRequest(chapter: SChapter): Request = GET(chapter.url.replaceFirst(OLD_URL, baseUrl), headers)

    private fun authWarningIntercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())

        if (response.request.url.toString().contains("wp-login.php")) {
            response.close()
            throw IOException("É necessário realizar o login via WebView para acessar a fonte.")
        }

        return response
    }

    companion object {
        private const val OLD_URL = "https://fbsquadx.com"
    }
}
