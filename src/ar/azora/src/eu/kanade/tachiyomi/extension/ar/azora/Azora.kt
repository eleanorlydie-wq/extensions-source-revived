package eu.kanade.tachiyomi.extension.ar.azora

import eu.kanade.tachiyomi.multisrc.iken.Chapter
import eu.kanade.tachiyomi.multisrc.iken.Iken
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.parseAs
import okhttp3.Request
import okhttp3.Response

class Azora :
    Iken(
        "Azora",
        "ar",
        "https://azorafly.com",
        "https://api.azorafly.com",
    ) {

    override val versionId = 2

    override val chapterPagesFromHtml = true

    // The post endpoint no longer embeds chapters; they have their own endpoint keyed by post id.
    override fun chapterListRequest(manga: SManga): Request {
        val slug = manga.url.substringBeforeLast("#")
        val id = manga.url.substringAfterLast("#")
        return GET("$apiUrl/api/post/chapters?postId=$id&take=$CHAPTER_LIMIT#$slug", headers)
    }

    override fun chapterListParse(response: Response): List<SChapter> {
        val slug = response.request.url.fragment
        return response.parseAs<List<Chapter>>()
            .filter { it.isVisible() }
            .map { it.toSChapter(slug) }
            .asReversed()
    }
}

private const val CHAPTER_LIMIT = 10000
