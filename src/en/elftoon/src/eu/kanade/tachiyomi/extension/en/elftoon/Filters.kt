package eu.kanade.tachiyomi.extension.en.elftoon

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

fun getFilters() = FilterList(
    SortFilter(),
    StatusFilter(),
    TypeFilter(),
    OriginFilter(),
    GenreFilter(),
)

class SortFilter(default: String = "updated") :
    Filter.Select<String>(
        "Sort",
        sortOptions.map { it.first }.toTypedArray(),
        sortOptions.indexOfFirst { it.second == default },
    ),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        url.addQueryParameter("sort", sortOptions[state].second)
    }
}

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

abstract class CheckBoxGroup(name: String, private val parameter: String, options: List<Pair<String, String>>) :
    Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val selected = state.filter { it.state }
        if (selected.isNotEmpty()) {
            url.addQueryParameter(parameter, selected.joinToString(",") { it.value })
        }
    }
}

class StatusFilter : CheckBoxGroup("Status", "status", statusOptions)

class TypeFilter : CheckBoxGroup("Type", "type", typeOptions)

class OriginFilter : CheckBoxGroup("Origin", "origin", originOptions)

class GenreOption(name: String, val value: String) : Filter.TriState(name)

class GenreFilter :
    Filter.Group<GenreOption>("Genres", genreOptions.map { GenreOption(it.first, it.second) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val included = state.filter { it.isIncluded() }
        if (included.isNotEmpty()) {
            url.addQueryParameter("genre", included.joinToString(",") { it.value })
        }
        val excluded = state.filter { it.isExcluded() }
        if (excluded.isNotEmpty()) {
            url.addQueryParameter("exgenre", excluded.joinToString(",") { it.value })
        }
    }
}

private val sortOptions = listOf(
    "Recently Updated" to "updated",
    "Most Bookmarked" to "popular",
    "Most Viewed" to "views",
    "Longest" to "longest",
    "Trending" to "trending",
    "Top Rated" to "rating",
    "Newest" to "newest",
)

private val statusOptions = listOf(
    "Ongoing" to "Ongoing",
    "Completed" to "Completed",
    "Hiatus" to "Hiatus",
    "Dropped" to "Dropped",
    "Discontinued" to "Discontinued",
    "Upcoming" to "Upcoming",
)

private val typeOptions = listOf(
    "Manhwa" to "Manhwa",
    "Manhua" to "Manhua",
    "Manga" to "Manga",
    "Webtoon" to "Webtoon",
)

private val originOptions = listOf(
    "Korean" to "KOREAN",
    "Japanese" to "JAPANESE",
    "Chinese" to "CHINESE",
    "Other" to "OTHER",
)

private val genreOptions = listOf(
    "Action" to "action",
    "Adventure" to "adventure",
    "Apocalypse" to "apocalypse",
    "Comedy" to "comedy",
    "Cooking" to "cooking",
    "Cultivation" to "cultivation",
    "Demons" to "demons",
    "Drama" to "drama",
    "Ecchi" to "ecchi",
    "Fantasy" to "fantasy",
    "Ghosts" to "ghosts",
    "Harem" to "harem",
    "Historical" to "historical",
    "Horror" to "horror",
    "Isekai" to "isekai",
    "Magic" to "magic",
    "Martial Arts" to "martial-arts",
    "Mature" to "mature",
    "Military" to "military",
    "Modern" to "modern",
    "Monsters" to "monsters",
    "Murim" to "murim",
    "Mystery" to "mystery",
    "Philosophical" to "philosophical",
    "Post-Apocalyptic" to "post-apocalyptic",
    "Psychological" to "psychological",
    "Rebirth" to "rebirth",
    "Reincarnation" to "reincarnation",
    "Romance" to "romance",
    "School Life" to "school-life",
    "Sci-Fi" to "sci-fi",
    "Shounen" to "shounen",
    "Slice of Life" to "slice-of-life",
    "Sports" to "sports",
    "Superhero" to "superhero",
    "Supernatural" to "supernatural",
    "Survival" to "survival",
    "System" to "system",
    "Thriller" to "thriller",
    "Time Travel" to "time-travel",
    "Tragedy" to "tragedy",
    "Video Games" to "video-games",
    "Virtual Reality" to "virtual-reality",
    "Wuxia" to "wuxia",
)
