package eu.kanade.tachiyomi.extension.en.asmotoon

import eu.kanade.tachiyomi.multisrc.keyoapp.KeyoappV2
import keiyoushi.network.rateLimit
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.time.Duration.Companion.seconds

class Asmotoon :
    KeyoappV2(
        "Asmodeus Scans",
        "https://asmotoon.com",
        "en",
    ) {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    override val client = super
        .client
        .newBuilder()
        .rateLimit(3, 5.seconds) { it.host == baseUrlHost }
        .build()
}
