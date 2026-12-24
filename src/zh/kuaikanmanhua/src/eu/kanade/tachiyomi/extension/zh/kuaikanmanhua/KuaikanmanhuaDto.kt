package eu.kanade.tachiyomi.extension.zh.kuaikanmanhua

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class WebSearchPayload(val data: List<WebSearchData> = emptyList())

@Serializable
internal data class WebSearchData(val dataList: List<WebManga> = emptyList())

@Serializable
internal data class WebManga(
    val id: Int,
    val title: String,
    @SerialName("vertical_image_url") val verticalImageUrl: String,
)

@Serializable
internal data class ApiSearchResponse(
    val data: ApiSearchData? = null,
)

@Serializable
internal data class ApiSearchData(
    val hit: List<ApiManga>? = null,
    val since: Int = -1,
)

@Serializable
internal data class ApiManga(
    val id: Int,
    val title: String,
    @SerialName("vertical_image_url") val verticalImageUrl: String,
)

@Serializable
internal data class WebMangaPayload(val data: List<WebMangaData>)

@Serializable
internal data class WebMangaData(
    val topicInfo: WebMangaDetails,
    val comics: List<WebMangaChapter> = emptyList(),
    val comicList: List<WebMangaChapter> = emptyList(),
)

@Serializable
internal data class WebMangaDetails(
    val title: String,
    @SerialName("vertical_image_url") val verticalImageUrl: String,
    val user: WebUser,
    val description: String,
    @SerialName("update_status") val updateStatus: String,
    val tags: List<String> = emptyList(),
)

@Serializable
internal data class WebUser(val nickname: String)

@Serializable
internal data class WebMangaChapter(
    val id: Int,
    val title: String,
    // "yy-MM-dd" on the desktop page, milliseconds on the mobile page
    @SerialName("created_at") val createdAt: JsonPrimitive,
    private val locked: Boolean = false,
    @SerialName("can_view") private val canView: Boolean = true,
) {
    val isLocked get() = locked || !canView
}

@Serializable
internal data class WebChapterPayload(val data: List<WebChapterData> = emptyList())

@Serializable
internal data class WebChapterData(val res: WebChapterResponse)

@Serializable
internal data class WebChapterResponse(val data: WebChapterResponseData)

@Serializable
internal data class WebChapterResponseData(@SerialName("comic_info") val comicInfo: WebChapter)

@Serializable
internal data class WebChapter(@SerialName("comic_images") val comicImages: List<WebPage> = emptyList())

@Serializable
internal data class WebPage(private val url: String, private val url1280: String? = null) {
    val imageUrl get() = url1280 ?: url
}
