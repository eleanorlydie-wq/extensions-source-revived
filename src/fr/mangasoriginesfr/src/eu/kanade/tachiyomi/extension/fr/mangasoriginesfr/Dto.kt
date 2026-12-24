package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.HttpUrl

@Serializable
class CatalogueDto(
    val base: String,
    private val types: List<String>,
    private val genres: List<JsonArray>,
    @SerialName("s") private val entries: List<JsonArray>,
) {
    fun toEntries(): List<Entry> {
        val genreSlugs = genres.map { it[1].jsonPrimitive.content }
        return entries.map { Entry(it, types, genreSlugs) }
    }
}

// Catalogue entries are positional arrays
class Entry(data: JsonArray, types: List<String>, genreSlugs: List<String>) {
    val title = data[1].jsonPrimitive.content
    private val slug = data[2].jsonPrimitive.content
    private val cover = data[3].jsonPrimitive.content
    val type = types.getOrNull(data[5].jsonPrimitive.int)
    val genres = data[6].jsonArray.mapNotNull { genreSlugs.getOrNull(it.jsonPrimitive.int) }
    val weekViews = data[7].jsonPrimitive.int
    val views = data[8].jsonPrimitive.int
    val rating = data[9].jsonPrimitive.double
    val completed = data[10].jsonPrimitive.int == 1
    val updatedAt = data[12].jsonPrimitive.long
    val altNames = data[13].jsonPrimitive.content

    // Entries keep the address format of the old site so that libraries stay valid
    fun toSManga(base: HttpUrl) = SManga.create().apply {
        url = "/catalogues/$slug/"
        title = this@Entry.title
        thumbnail_url = base.resolve(cover)?.toString()
    }
}

@Serializable
class SeriesResponseDto(
    @SerialName("s") val series: SeriesDto,
)

@Serializable
class SeriesDto(
    @SerialName("t") private val title: String,
    @SerialName("couv") private val cover: String,
    private val type: String,
    private val genres: List<GenreDto>,
    @SerialName("auteurs") private val authors: List<String>,
    @SerialName("artistes") private val artists: List<String>,
    @SerialName("statut") private val status: String,
    private val synopsis: String,
    @SerialName("autres") private val altNames: String,
    @SerialName("chapitres") val chapters: List<ChapterDto>,
) {
    fun toSManga(baseUrl: HttpUrl) = SManga.create().apply {
        title = this@SeriesDto.title
        thumbnail_url = baseUrl.resolve(cover)?.toString()
        author = authors.joinToString().ifEmpty { null }
        artist = artists.joinToString().ifEmpty { null }
        genre = (genres.map { it.name } + type.replaceFirstChar { it.uppercase() })
            .filter(String::isNotBlank)
            .distinct()
            .joinToString()
        status = when (this@SeriesDto.status) {
            "on-going" -> SManga.ONGOING
            "end", "completed" -> SManga.COMPLETED
            "on-hold" -> SManga.ON_HIATUS
            "canceled" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
        description = buildString {
            append(synopsis.replace("\r\n", "\n"))
            if (altNames.isNotBlank()) append("\n\nAutres titres : ", altNames)
        }.trim()
    }
}

@Serializable
class GenreDto(
    @SerialName("nom") val name: String,
)

@Serializable
class ChapterDto(
    @SerialName("nom") private val name: String,
    @SerialName("ext") private val subtitle: String,
    private val slug: String,
    private val date: Long,
) {
    fun toSChapter(mangaUrl: String) = SChapter.create().apply {
        url = "$mangaUrl$slug/?style=list"
        name = if (subtitle.isBlank()) this@ChapterDto.name else "${this@ChapterDto.name} - $subtitle"
        date_upload = date * 1000
    }
}

@Serializable
class ReaderDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    @SerialName("u") val url: String,
)
