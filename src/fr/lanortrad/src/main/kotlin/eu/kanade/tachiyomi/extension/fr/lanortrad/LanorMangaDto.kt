package eu.kanade.tachiyomi.extension.fr.lanortrad

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
class LanorMangaDto(
    val id: String = "",
    val title: String = "",
    val genres: List<String> = emptyList(),
    val status: String = "",
    val description: String = "",
    val cover: String = "",
    val author: String = "",
    val artist: String = "",
)

@Serializable
class SeriesChaptersDto(
    @SerialName("p") private val folderPrefix: String = "",
    @SerialName("c") private val chapters: List<JsonArray> = emptyList(),
) {
    val entries get() = chapters.map { ChapterEntry(it, folderPrefix) }
}

// ["138.5", <page count>, {"d": <date>, "f": <folder>, "p": <folder prefix>}]
class ChapterEntry(data: JsonArray, defaultPrefix: String) {
    private val options: JsonObject? = data.getOrNull(2)?.jsonObject

    val number: String = data[0].jsonPrimitive.content
    val date: String? = option("d")
    val folder: String = option("f") ?: ((option("p") ?: defaultPrefix) + number)
    val isOneshot: Boolean get() = folder == "Oneshot"

    private fun option(key: String): String? = options?.get(key)?.jsonPrimitive?.content
}

@Serializable
class PageFilesDto(
    @SerialName("f") val files: List<String> = emptyList(),
)
