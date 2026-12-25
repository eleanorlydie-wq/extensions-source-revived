package eu.kanade.tachiyomi.extension.tr.mangatilkisi

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.source.model.SChapter
import okhttp3.FormBody
import okhttp3.Request
import java.text.SimpleDateFormat
import java.util.Locale

class MangaTilkisi :
    Madara(
        "MangaTilkisi",
        "https://www.tilkiscans.com",
        "tr",
        dateFormat = SimpleDateFormat("dd/MM/yyyy", Locale("tr")),
    ) {
    override val useLoadMoreRequest = LoadMoreStrategy.Always
    override val useNewChapterEndpoint = true

    override val mangaDetailsSelectorThumbnail = "div.mgcr-modern-card__cover img"
    override val mangaDetailsSelectorStatus = "div.mgcr-modern-card__fact:contains(Durum) strong"
    override val mangaDetailsSelectorGenre = "div.mgcr-modern-card__genres a"

    // The first link of an entry only holds its picture
    override val chapterUrlSelector = "a:not(.chapter-thumbnail)"

    override fun pageListRequest(chapter: SChapter): Request {
        val payload = FormBody.Builder()
            .add("verified", "1")
            .build()
        return POST(chapter.url, headers, payload)
    }
}
