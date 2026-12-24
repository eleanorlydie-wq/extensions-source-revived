package eu.kanade.tachiyomi.extension.ja.cycomi

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable
import java.text.Normalizer

@Serializable
class NextData<T>(
    val props: Props<T>,
)

@Serializable
class Props<T>(
    val pageProps: T,
)

@Serializable
class RankingList(
    val rankingTitleList: List<TitleList>,
)

@Serializable
class MangaData(
    val data: MangaTitles,
)

@Serializable
class MangaTitles(
    val titles: List<TitleList>,
)

@Serializable
class TitleList(
    private val titleId: Int,
    private val titleName: String,
    private val image: String,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = titleId.toString()
        title = titleName
        thumbnail_url = image
    }
}

@Serializable
class TitlePage(
    val fallback: Map<String, MangaResponse>,
)

@Serializable
class MangaResponse(
    val data: MangaDetails,
)

@Serializable
class MangaDetails(
    private val author: String?,
    private val body: String?,
    private val image: String?,
    private val titleId: Int,
    private val titleName: String,
    private val serialType: String,
) {
    fun toSManga(): SManga = SManga.create().apply {
        url = titleId.toString()
        title = titleName
        author = this@MangaDetails.author
        description = body
        thumbnail_url = image
        status = if (serialType == "end" || serialType == "shot") SManga.COMPLETED else SManga.ONGOING
    }
}

@Serializable
class ChapterListResponse(
    val data: List<ChapterDetails>,
)

@Serializable
class ChapterDetails(
    val id: Int,
    private val titleId: Int,
    private val name: String,
    private val subName: String?,
    private val startAt: Long,
) {
    fun toSChapter(isLocked: Boolean): SChapter = SChapter.create().apply {
        url = "$id#$titleId"
        val lockPrefix = if (isLocked) "🔒 " else ""
        val sub = if (subName.isNullOrEmpty()) "" else " - $subName"
        name = "$lockPrefix${this@ChapterDetails.name}$sub"
        date_upload = startAt
        chapter_number = number
    }

    // Names carry full-width digits, which the app does not read: 第３８０.５話, 第１７話①
    private val number: Float
        get() {
            val match = NUMBER_REGEX.find(Normalizer.normalize(name, Normalizer.Form.NFKC)) ?: return -1f
            val (number, part) = match.destructured
            return (if (part.isEmpty()) number else "$number.$part").toFloatOrNull() ?: -1f
        }

    companion object {
        private val NUMBER_REGEX = Regex("""第([\d.]+)話(\d?)""")
    }
}

@Serializable
class ChapterStatusResponse(
    val data: List<ChapterStatus>,
)

@Serializable
class ChapterStatus(
    val id: Int,
    private val isFreeCampaign: Boolean? = null,
    private val purchaseUseCoin: Int? = null,
    private val rentalUseCoin: Int? = null,
    private val rentalExpirationAt: Long? = null,
) {
    val isLocked: Boolean
        get() = isFreeCampaign == false && (purchaseUseCoin != 0 || rentalUseCoin != 0) && rentalExpirationAt == null
}

@Serializable
class ViewerResponse(
    val data: ViewerData,
)

@Serializable
class ViewerData(
    val pages: List<ViewerPages>,
)

@Serializable
class ViewerPages(
    val image: String,
    val pageNumber: Int,
)

@Suppress("unused")
@Serializable
class ViewerRequestBody(
    val titleId: Int,
    val chapterId: Int,
)
