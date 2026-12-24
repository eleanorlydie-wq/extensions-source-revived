package eu.kanade.tachiyomi.extension.vi.truyentranhdammy

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.model.SChapter
import keiyoushi.utils.tryParse
import okhttp3.Request
import org.jsoup.nodes.Element
import java.text.SimpleDateFormat
import java.util.Locale

class TruyenTranhDamMy :
    Madara(
        "Truyện tranh đam mỹ",
        "https://meomeoteam.site",
        "vi",
        SimpleDateFormat("'Tháng' M d, yyyy", Locale.ROOT),
    ) {
    override val useLoadMoreRequest = LoadMoreStrategy.Never

    // Chapters are stored with the full address, keep the old domain in it so read marks survive the move
    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        url = url.replaceFirst(baseUrl, OLD_URL)
    }

    // "Tháng 3 27, 2024" is a date, the theme would read it as "3 months ago"
    override fun parseChapterDate(date: String?): Long = dateFormat.tryParse(date).takeIf { it != 0L }
        ?: super.parseChapterDate(date)

    override fun pageListRequest(chapter: SChapter): Request = GET(chapter.url.replaceFirst(OLD_URL, baseUrl), headers)

    companion object {
        private const val OLD_URL = "https://truyentranhdammyy.site"
    }
}
