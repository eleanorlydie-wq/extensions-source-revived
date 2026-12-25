package eu.kanade.tachiyomi.extension.vi.truyentuoitho

import android.util.Base64
import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.asObservable
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.rateLimit
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Document
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale

class TruyenTuoiTho :
    Madara(
        "TruyenTuoiTho",
        "https://truyentuoitho.com",
        "vi",
        SimpleDateFormat("dd/MM/yyyy", Locale.ROOT),
    ) {

    override val client: OkHttpClient = network.client.newBuilder()
        .rateLimit(3) { it.host == "truyentuoitho.com" && "/wp-content/uploads/" !in it.encodedPath }
        .rateLimit(10)
        .build()

    override val filterNonMangaItems = false

    override val useNewChapterEndpoint = true

    // The title page has no chapters, so they are requested directly. The site redirects the page of a title
    // whose address has changed, but not this request: then the page is loaded first.
    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = client.newCall(xhrChaptersRequest(baseUrl + manga.url))
        .asObservable()
        .flatMap { response ->
            val chapters = if (response.isSuccessful) chapterListParse(response) else emptyList()
            response.close()
            if (chapters.isNotEmpty()) Observable.just(chapters) else super.fetchChapterList(manga)
        }

    override fun xhrChaptersRequest(mangaUrl: String): Request {
        val normalizedMangaUrl = mangaUrl.removeSuffix("/")
        val chapterHeaders = xhrHeaders.newBuilder()
            .set("Referer", "$normalizedMangaUrl/")
            .set("Origin", baseUrl)
            .build()

        return POST("$normalizedMangaUrl/ajax/chapters/?t=1", chapterHeaders)
    }

    override fun pageListParse(document: Document): List<Page> {
        val defaultPages = super.pageListParse(document)
        if (defaultPages.isNotEmpty()) return defaultPages

        val decodedPayload = document.select("div.reading-content script")
            .map { script ->
                runCatching { decodeProtectedPayload(script.data()) }.getOrNull()
            }
            .firstInstanceOrNull<String>()
            ?: return emptyList()

        val images = runCatching {
            decodedPayload.parseAs<ChapterImagesPayload>().images
        }.getOrElse { emptyList() }

        return images.mapIndexed { index, imageUrl ->
            Page(index, document.location(), imageUrl)
        }
    }

    private fun decodeProtectedPayload(script: String): String {
        if (!script.contains("split('').reverse().join('')") || !script.contains("JSON[atob('cGFyc2U=')]")) {
            error("Not a protected payload script")
        }

        val match = protectedPayloadRegex.find(script) ?: error("Protected payload not found")
        val key = buildString {
            append(match.groupValues[1].decodeBase64())
            append(match.groupValues[2].decodeBase64())
            append(match.groupValues[3].decodeBase64())
            append(match.groupValues[4].decodeBase64())
        }
        if (key.isEmpty()) error("Protected payload key is empty")

        val encrypted = match.groupValues[5]
        return encrypted.reversed().decodeBase64().xorWithKey(key)
    }

    private fun String.decodeBase64(): String = String(Base64.decode(this, Base64.DEFAULT), Charsets.UTF_8)

    private fun String.xorWithKey(key: String): String {
        val output = CharArray(length)
        forEachIndexed { index, ch ->
            output[index] = (ch.code xor key[index % key.length].code).toChar()
        }
        return String(output)
    }

    @Serializable
    private class ChapterImagesPayload(
        val images: List<String> = emptyList(),
    )

    companion object {
        private val protectedPayloadRegex = Regex(
            """const\s+[^;]+?=atob\('([^']+)'\),[^;]+?=atob\('([^']+)'\),[^;]+?=atob\('([^']+)'\),[^;]+?=atob\('([^']+)'\),[^;]+?='([^']+)'""",
            RegexOption.DOT_MATCHES_ALL,
        )
    }
}
