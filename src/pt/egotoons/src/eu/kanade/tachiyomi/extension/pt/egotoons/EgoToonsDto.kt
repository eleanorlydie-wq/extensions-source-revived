package eu.kanade.tachiyomi.extension.pt.egotoons

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Serializable
class EgoToonsMangaListDto(
    @SerialName("obras") val mangas: List<EgoToonsMangaDto>,
    val pagination: EgoToonsPaginationDto,
)

@Serializable
class EgoToonsMangaDetailsDto(
    @SerialName("obra") val manga: EgoToonsMangaDto,
)

@Serializable
class EgoToonsPaginationDto(
    val hasNextPage: Boolean,
    @SerialName("totalPaginas") val totalPages: Int,
)

@Serializable
class EgoToonsMangaDto(
    private val id: Int,
    @SerialName("nome") private val title: String,
    @SerialName("imagem") private val cover: String? = null,
    @SerialName("descricao") private val synopsis: String? = null,
    @SerialName("formato_nome") private val format: String? = null,
    @SerialName("status_nome") private val status: String? = null,
    private val tags: List<TagDto> = emptyList(),
) {
    @Serializable
    class TagDto(
        @SerialName("nome") val name: String,
    )

    fun toSManga(baseUrl: String): SManga = SManga.create().apply {
        title = this@EgoToonsMangaDto.title
        thumbnail_url = cover?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
        url = "obra/$id"
        description = synopsis?.let { Jsoup.parseBodyFragment(it).text() }
        genre = (listOfNotNull(format?.takeIf { it.isNotBlank() }) + tags.map { it.name })
            .distinct()
            .joinToString()
        status = when (this@EgoToonsMangaDto.status?.lowercase()) {
            "ativo", "em andamento" -> SManga.ONGOING
            "hiato" -> SManga.ON_HIATUS
            "finalizado", "completo" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class EgoToonsChapterListDto(
    @SerialName("capitulos") val chapters: List<EgoToonsChapterDto>,
    val pagination: EgoToonsPaginationDto,
)

@Serializable
class EgoToonsChapterDetailsDto(
    @SerialName("capitulo") val chapter: EgoToonsChapterDto,
)

@Serializable
class EgoToonsChapterDto(
    val id: Int,
    @SerialName("numero_key") private val number: String,
    @SerialName("titulo") private val title: String? = null,
    @SerialName("criado_em") private val createdAt: String? = null,
) {
    fun toSChapter(mangaId: String): SChapter = SChapter.create().apply {
        val chapterName = "Capítulo $number"

        name = when {
            title.isNullOrBlank() -> chapterName
            title.contains(number) -> title
            else -> "$chapterName - $title"
        }
        chapter_number = number.toFloatOrNull() ?: -1f
        date_upload = dateFormat.tryParse(createdAt)
        url = "obra/$mangaId/capitulo/$number"
    }
}

@Serializable
class EgoToonsManifestDto(
    val pages: List<PageDto>,
    val nextOffset: Int? = null,
) {
    @Serializable
    class PageDto(
        val index: Int,
        val url: String,
    )
}

// The fraction and offset (always +00:00) after the seconds are ignored
private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
    timeZone = TimeZone.getTimeZone("UTC")
}
