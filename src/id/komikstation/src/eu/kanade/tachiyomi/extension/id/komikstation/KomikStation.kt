package eu.kanade.tachiyomi.extension.id.komikstation

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.rateLimit
import okhttp3.OkHttpClient
import org.jsoup.nodes.Element

class KomikStation : MangaThemesia("Komik Station", "https://komikstation.org", "id") {
    // Formerly "Komik Station (WP Manga Stream)"
    override val id = 6148605743576635261

    override val client: OkHttpClient = super.client.newBuilder()
        // Covers and chapter pictures do not count, a list with 30 covers would take seven seconds.
        .rateLimit(4) { it.host == "komikstation.org" && !it.encodedPath.startsWith("/wp-content/") }
        .build()

    override val projectPageString = "/project-list"

    override val hasProjectPage = true

    // Each picture is there twice, the second time for browsers without scripts.
    override val pageSelector = "div#readerarea img:not(noscript img)"

    // The first picture of a card is the flag of the country.
    override fun searchMangaFromElement(element: Element): SManga = super.searchMangaFromElement(element).apply {
        element.selectFirst("img.ts-post-image")?.let { thumbnail_url = it.imgAttr() }
    }
}
