package eu.kanade.tachiyomi.extension.es.akaya

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

@Serializable
class ChapterDataDto(
    private val images: List<ChapterImageDto>? = null,
) {
    val sortedImages get() = images?.sortedBy { it.orderSort } ?: emptyList()
}

@Serializable
class ChapterImageDto(
    val image: String,
    @SerialName("order_sort") val orderSort: Int = 0,
)

@Serializable
class LivewireResponseDto(
    private val components: List<LivewireComponentDto>,
) {
    fun toDocument(baseUrl: String): Document = Jsoup.parse(components.first().effects.html, baseUrl)
}

@Serializable
class LivewireComponentDto(
    val effects: LivewireEffectsDto,
)

@Serializable
class LivewireEffectsDto(
    val html: String,
)
