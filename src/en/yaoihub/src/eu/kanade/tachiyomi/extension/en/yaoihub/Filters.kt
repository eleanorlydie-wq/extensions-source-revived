package eu.kanade.tachiyomi.extension.en.yaoihub

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Select<String>("Sort", sortOptions.map { it.first }.toTypedArray()) {
    val selected get() = sortOptions[state].second
}

class CheckBoxFilter(name: String, val value: String) : Filter.CheckBox(name)

abstract class CheckBoxGroup(name: String, val param: String, options: List<Pair<String, String>>) : Filter.Group<CheckBoxFilter>(name, options.map { CheckBoxFilter(it.first, it.second) }) {
    val selected get() = state.filter { it.state }.map { it.value }
}

class TypeFilter : CheckBoxGroup("Type", "type", typeOptions)

class StatusFilter : CheckBoxGroup("Status", "status", statusOptions)

class GenreFilter : CheckBoxGroup("Genre", "genre", genreOptions)

private val sortOptions = listOf(
    "Most popular" to "popular",
    "Most viewed" to "views",
    "Highest rated" to "rating",
    "Newest" to "newest",
    "Recently updated" to "updated",
    "Most followed" to "follows",
    "Alphabetical (A-Z)" to "a-z",
    "Alphabetical (Z-A)" to "z-a",
)

private val typeOptions = listOf(
    "Manga" to "MANGA",
    "Manhwa" to "MANHWA",
    "Manhua" to "MANHUA",
    "Webtoon" to "WEBTOON",
    "Comic" to "COMIC",
)

private val statusOptions = listOf(
    "Ongoing" to "ONGOING",
    "Completed" to "COMPLETED",
    "On hiatus" to "HIATUS",
    "Cancelled" to "CANCELLED",
    "Coming soon" to "UPCOMING",
)

private val genreOptions = listOf(
    "BL" to "bl",
    "Yaoi" to "yaoi",
    "Shounen Ai" to "shounen-ai",
    "Romance" to "romance",
    "Drama" to "drama",
    "Comedy" to "comedy",
    "Fantasy" to "fantasy",
    "Action" to "action",
    "Adventure" to "adventure",
    "Mystery" to "mystery",
    "Thriller" to "thriller",
    "Horror" to "horror",
    "Supernatural" to "supernatural",
    "Historical" to "historical",
    "Psychological" to "psychological",
    "Slice of Life" to "slice-of-life",
    "Office" to "office",
    "Sports" to "sports",
    "Sci-Fi" to "sci-fi",
    "Isekai" to "isekai",
    "Omegaverse" to "omegaverse",
    "Smut" to "smut",
    "Mature" to "mature",
    "Tragedy" to "tragedy",
    "Bara" to "bara",
    "GL" to "gl",
    "Yuri" to "yuri",
    "Josei" to "josei",
    "Seinen" to "seinen",
)
