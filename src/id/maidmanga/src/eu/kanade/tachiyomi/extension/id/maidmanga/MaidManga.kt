package eu.kanade.tachiyomi.extension.id.maidmanga

import eu.kanade.tachiyomi.multisrc.zmanga.ZManga
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SManga
import org.jsoup.nodes.Document
import java.text.SimpleDateFormat
import java.util.Locale

class MaidManga : ZManga("Maid - Manga", "https://www.maid.my.id", "id", SimpleDateFormat("MMM d, yyyy", Locale("id"))) {
    override val hasProjectPage = true

    // The images are lazy loaded: "src" is an empty placeholder and a <noscript> repeats every image.
    override fun mangaDetailsParse(document: Document): SManga = super.mangaDetailsParse(document).apply {
        val cover = document.select("div.series-thumb img")
        thumbnail_url = cover.attr("abs:data-lazy-src").ifEmpty { cover.attr("abs:src") }
    }

    override fun pageListParse(document: Document): List<Page> {
        document.select("div.reader-area noscript").remove()
        return document.select("div.reader-area img").mapIndexed { i, img ->
            Page(i, imageUrl = img.attr("abs:data-lazy-src").ifEmpty { img.attr("abs:src") })
        }
    }
}
