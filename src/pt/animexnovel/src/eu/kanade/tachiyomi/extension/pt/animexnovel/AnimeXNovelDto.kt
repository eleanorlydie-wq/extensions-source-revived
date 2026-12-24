package eu.kanade.tachiyomi.extension.pt.animexnovel

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.parser.Parser
import java.text.SimpleDateFormat
import java.util.Locale

@Serializable
class MangaDto(
    val description: String? = null,
    private val genre: JsonElement? = null,
    private val creativeWorkStatus: String? = null,
) {
    val genres get() = (genre as? JsonArray ?: listOfNotNull(genre))
        .joinToString { it.jsonPrimitive.content }

    val status get() = when (creativeWorkStatus?.lowercase()) {
        "ongoing" -> SManga.ONGOING
        "completed" -> SManga.COMPLETED
        "published" -> SManga.PUBLISHING_FINISHED
        else -> SManga.UNKNOWN
    }
}

@Serializable
class ChapterDto(
    private val title: Title,
    private val date: String,
    private val slug: String,
) {

    fun toSChapter() = SChapter.create().apply {
        name = title.value.substringAfter(";")
            .ifBlank { title.value }
            .let { Parser.unescapeEntities(it, false).trim() }
        date_upload = DATE_FORMAT.tryParse(date)
        url = "/manga/$slug"
    }

    companion object {
        private val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
    }
}

@Serializable
class Title(
    @SerialName("rendered")
    val value: String,
)
