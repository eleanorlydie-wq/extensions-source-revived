package eu.kanade.tachiyomi.extension.en.suryascans

import eu.kanade.tachiyomi.multisrc.keyoapp.KeyoappV2
import keiyoushi.network.rateLimit
import kotlin.time.Duration.Companion.seconds

class GenzToons :
    KeyoappV2(
        "Genz Toons",
        "https://genztoons.net",
        "en",
    ) {

    override val client = super.client.newBuilder()
        .connectTimeout(90.seconds)
        .writeTimeout(90.seconds)
        .readTimeout(90.seconds)
        .rateLimit(3)
        .build()
}
