package eu.kanade.tachiyomi.extension.en.webcomics

import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.serialization.Serializable

@Serializable
data class ChapterWrapper(
    val `data`: Data,
) {
    val chapters get() = data.list
    val manga get() = data.book
}

@Serializable
data class Data(
    val list: List<ChapterDto>,
    val book: Book,
)

@Serializable
data class Book(
    val manga_id: String,
    val name: String,
)

@Serializable
data class ChapterDto(
    val chapter_id: String,
    val index: Int,
    val is_last: Boolean,
    val is_paid: Boolean,
    val is_pay: Boolean,
    val name: String,
    val update_time: Long,
)

@Serializable
class DataWrapper<T>(
    val code: Int,
    val data: T,
)

@Serializable
class SearchBody(
    val word: String,
    val page: Int,
    val size: Int,
)

@Serializable
class BookBody(
    val book_id: String,
)

@Serializable
class ChapterDetailBody(
    val book_id: String,
    val chapter_id: String,
    val index: Int,
)

@Serializable
class BookList(
    private val list: List<BookItem>,
    private val pagination: Pagination,
) {
    fun toMangasPage() = MangasPage(list.map { it.toSManga() }, pagination.next)
}

@Serializable
class Pagination(
    val next: Boolean,
)

@Serializable
class BookItem(
    private val book_id: String,
    private val name: String,
    private val cover: String? = null,
) {
    // The address format of the old site, the current one redirects it to its own
    fun toSManga() = SManga.create().apply {
        url = "/comic/${name.replace(SEPARATOR_REGEX, "-")}/$book_id"
        title = name
        thumbnail_url = cover
    }
}

@Serializable
class BookDetails(
    private val name: String,
    private val cover: String? = null,
    private val author: String? = null,
    private val description: String? = null,
    private val category: List<String>? = null,
    private val bookTags: List<String>? = null,
    private val status: String? = null,
) {
    fun toSManga() = SManga.create().apply {
        title = name
        thumbnail_url = cover
        author = this@BookDetails.author
        description = this@BookDetails.description
        genre = (category.orEmpty() + bookTags.orEmpty()).distinct().joinToString()
        status = when (this@BookDetails.status) {
            "Ongoing" -> SManga.ONGOING
            "Completed" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
    }
}

@Serializable
class ImageList(
    val base_url: String,
    val images: List<Image>,
)

@Serializable
class Image(
    val url: String,
)

private val SEPARATOR_REGEX = """[\p{P}\s]+""".toRegex()
