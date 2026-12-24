package eu.kanade.tachiyomi.extension.ru.desu

import kotlinx.serialization.Serializable

@Serializable
class SearchDto(
    val templateHtml: String,
)

@Serializable
class MangaWrapperDto(
    val manga: MangaDetDto,
)

@Serializable
class MangaDetDto(
    val id: Long,
    val name: String,
    val russian: String,
    val kind: String? = null,
    val description: String? = null,
    val score: ScoreDto? = null,
    val content_rating: String? = null,
    val synonyms: List<String>? = null,
    val cover: CoverDto? = null,
    val trans_status: String? = null,
    val status: String? = null,
    val genres: List<NameDto> = emptyList(),
    val authors: List<NameDto> = emptyList(),
) {
    @Serializable
    class ScoreDto(
        val value: Float? = null,
        val votes: Long? = null,
    )

    @Serializable
    class CoverDto(
        val preview: String? = null,
    )

    @Serializable
    class NameDto(
        val name: String,
    )
}

@Serializable
class ChapterListDto(
    val chapters: List<ChapterDto>,
)

@Serializable
class ChapterDto(
    val id: Long,
    val volume: String,
    val number: String,
    val title: String? = null,
    val publish_date: Long = 0,
)

@Serializable
class ChapterWrapperDto(
    val chapter: ChapterPagesDto,
)

@Serializable
class ChapterPagesDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val url: String,
)
