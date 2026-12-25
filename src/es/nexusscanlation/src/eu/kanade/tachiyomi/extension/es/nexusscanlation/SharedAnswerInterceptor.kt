package eu.kanade.tachiyomi.extension.es.nexusscanlation

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Details and chapters are loaded at the same time from the same address. Under the rate limit the second
 * request would only wait to get the same answer again, so it takes over the first one (once).
 */
class SharedAnswerInterceptor(private val isShared: (HttpUrl) -> Boolean) : Interceptor {
    private class Answer(val url: HttpUrl, val time: Long, val response: Response)

    private var answer: Answer? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!isShared(request.url)) return chain.proceed(request)

        return synchronized(this) {
            val stored = answer
            answer = null

            if (stored != null && stored.url == request.url && System.currentTimeMillis() - stored.time < MAX_AGE) {
                stored.response
            } else {
                chain.proceed(request).also { response ->
                    if (response.isSuccessful) {
                        val copy = response.newBuilder().body(response.peekBody(Long.MAX_VALUE)).build()
                        answer = Answer(request.url, System.currentTimeMillis(), copy)
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_AGE = 10_000L
    }
}
