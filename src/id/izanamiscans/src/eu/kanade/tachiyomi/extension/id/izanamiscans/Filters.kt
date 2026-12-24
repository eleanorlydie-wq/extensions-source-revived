package eu.kanade.tachiyomi.extension.id.izanamiscans

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriFilter {
    fun addToUri(builder: HttpUrl.Builder)
}

abstract class SelectFilter(
    name: String,
    private val param: String,
    private val options: Array<Pair<String, String>>,
    default: String = "",
) : Filter.Select<String>(
    name,
    options.map { it.first }.toTypedArray(),
    options.indexOfFirst { it.second == default }.coerceAtLeast(0),
),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) builder.addQueryParameter(param, value)
    }
}

class SortFilter(default: String = "latest_update") :
    SelectFilter(
        "Urutkan",
        "browse_sort",
        arrayOf(
            "Latest Update" to "latest_update",
            "New Series" to "new_series",
            "Populer" to "popular",
            "Rating" to "rating",
            "A–Z" to "az",
        ),
        default,
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "browse_status",
        arrayOf(
            "Semua" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
            "Cancelled" to "cancelled",
        ),
    )

class FormatFilter :
    SelectFilter(
        "Format",
        "browse_format",
        arrayOf(
            "Semua" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Lainnya" to "other",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Tipe",
        "browse_type",
        arrayOf(
            "Semua" to "",
            "Mirror" to "mirror",
            "Project" to "project",
        ),
    )

class Genre(name: String, val value: String) : Filter.CheckBox(name)

class GenreFilter :
    Filter.Group<Genre>(
        "Genre",
        GENRES.map { Genre(it.first, it.second) },
    ),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.filter { it.state }.forEach { builder.addQueryParameter("browse_genres[]", it.value) }
    }
}

private val GENRES = arrayOf(
    "Action" to "action",
    "Adult" to "adult",
    "Adventure" to "adventure",
    "Comedy" to "comedy",
    "Demon" to "demon",
    "Drama" to "drama",
    "Ecchi" to "ecchi",
    "Fantasy" to "fantasy",
    "Gender Bender" to "gender-bender",
    "Harem" to "harem",
    "Historical" to "historical",
    "Horror" to "horror",
    "Josei" to "josei",
    "Magic" to "magic",
    "Martial Arts" to "martial-arts",
    "Mature" to "mature",
    "Mystery" to "mystery",
    "Psychological" to "psychological",
    "Romance" to "romance",
    "School Life" to "school-life",
    "Sci-fi" to "sci-fi",
    "Seinen" to "seinen",
    "Shoujo" to "shoujo",
    "Shoujo Ai" to "shoujo-ai",
    "Shounen" to "shounen",
    "Slice of Life" to "slice-of-life",
    "Smut" to "smut",
    "Sports" to "sports",
    "Supernatural" to "supernatural",
    "Thriller" to "thriller",
    "Tragedy" to "tragedy",
    "Yuri" to "yuri",
)
