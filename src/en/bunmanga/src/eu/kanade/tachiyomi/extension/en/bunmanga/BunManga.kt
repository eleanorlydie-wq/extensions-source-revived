package eu.kanade.tachiyomi.extension.en.bunmanga

import eu.kanade.tachiyomi.multisrc.madara.Madara
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

class BunManga : Madara("Bun Manga", "https://bunmanga.com", "en") {
    override val useLoadMoreRequest = LoadMoreStrategy.Always
    override val useNewChapterEndpoint = false

    override val client = super.client.newBuilder()
        .addInterceptor(::lockedChapterInterceptor)
        .build()

    // The newest chapters are answered with 403 and a password form
    private fun lockedChapterInterceptor(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code == 403 && "mhcl-lock-box" in response.peekBody(Long.MAX_VALUE).string()) {
            response.close()
            throw IOException("This chapter is locked. Open it in WebView and enter the password.")
        }
        return response
    }
}
