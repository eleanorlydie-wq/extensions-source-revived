package eu.kanade.tachiyomi.multisrc.initmanga

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

@Serializable
class Dto(
    val title: String? = null,
    val url: String? = null,
    private val thumb: String? = null,
    @SerialName("post_type") private val postType: String? = null,
) {
    val isManga get() = postType == null || postType == "manga"

    fun toSManga() = SManga.create().apply {
        this.title = this@Dto.title?.let { Jsoup.parseBodyFragment(it).text() } ?: ""
        val fullUrl = this@Dto.url.orEmpty()

        val urlPath = try {
            fullUrl.toHttpUrlOrNull()?.encodedPath ?: fullUrl
        } catch (_: Exception) {
            fullUrl
        }
        this.url = urlPath
        thumbnail_url = thumb
    }
}
