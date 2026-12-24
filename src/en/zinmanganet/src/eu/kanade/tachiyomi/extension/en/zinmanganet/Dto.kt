package eu.kanade.tachiyomi.extension.en.zinmanganet

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
class ChaptersResponse(val data: ChaptersDto)

@Serializable
class ChaptersDto(
    val chapters: List<ChapterDto>,
    @SerialName("current_page") val currentPage: Int,
    @SerialName("last_page") val lastPage: Int,
)

@Serializable
class ChapterDto(
    @SerialName("chapter_name") val name: String,
    @SerialName("chapter_slug") val slug: String,
    @SerialName("updated_at") val updatedAt: String? = null,
)

@Serializable
class BookDto(val author: List<PersonDto> = emptyList())

@Serializable
class PersonDto(val name: String)
