package eu.kanade.tachiyomi.multisrc.grouple

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable

@Serializable
class CatalogResponse(
    private val total: Int,
    private val offset: Int,
    private val limit: Int,
    val list: List<CatalogItem>,
) {
    val hasNextPage get() = offset + limit < total
}

@Serializable
class CatalogItem(
    private val name: String,
    private val picUrl: String?,
    private val elementId: ElementId,
) {
    fun toSManga() = SManga.create().apply {
        url = "/${elementId.linkName}"
        title = name
        thumbnail_url = picUrl
    }

    @Serializable
    class ElementId(
        val linkName: String,
    )
}
