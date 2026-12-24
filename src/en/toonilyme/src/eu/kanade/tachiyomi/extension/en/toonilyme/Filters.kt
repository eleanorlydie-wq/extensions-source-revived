package eu.kanade.tachiyomi.extension.en.toonilyme

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String>>,
    selected: String = "",
) : Filter.Select<String>(
    name,
    options.map { it.first }.toTypedArray(),
    options.indexOfFirst { it.second == selected }.coerceAtLeast(0),
),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        options[state].second.takeIf { it.isNotEmpty() }?.let { url.addQueryParameter(parameter, it) }
    }
}

class SortFilter(selected: String = "") :
    SelectFilter(
        "Sort By",
        "sort",
        listOf(
            "Best Match" to "",
            "Latest Updated" to "latest",
            "Recently Added" to "newest",
            "Most Followed" to "popular",
            "Highest Rating" to "rating",
            "Most Viewed: Today" to "views_today",
            "Most Viewed: 7 Days" to "views_7days",
            "Most Viewed: 30 Days" to "views_30days",
            "Most Viewed: All Time" to "views",
            "Most Chapters" to "chapters",
        ),
        selected,
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "All" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        "type",
        listOf(
            "All" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
        ),
    )

class Genre(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter :
    Filter.Group<Genre>("Genres", genres()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        val included = state.filter { it.isIncluded() }
        val excluded = state.filter { it.isExcluded() }
        if (included.isNotEmpty()) url.addQueryParameter("genres", included.joinToString(",") { it.slug })
        if (excluded.isNotEmpty()) url.addQueryParameter("exclude", excluded.joinToString(",") { it.slug })
    }
}

private fun genres() = listOf(
    Genre("Action", "action"),
    Genre("Adult", "adult"),
    Genre("Adventure", "adventure"),
    Genre("Age Gap", "age-gap"),
    Genre("All Ages", "all-ages"),
    Genre("Comedy", "comedy"),
    Genre("Comics", "comics"),
    Genre("Cooking", "cooking"),
    Genre("Crime", "crime"),
    Genre("Demons", "demons"),
    Genre("Doujinshi", "doujinshi"),
    Genre("Drama", "drama"),
    Genre("Ecchi", "ecchi"),
    Genre("Fantasy", "fantasy"),
    Genre("Fetish", "fetish"),
    Genre("Gender Bender", "gender-bender"),
    Genre("GL", "gl"),
    Genre("Harem", "harem"),
    Genre("Hentai", "hentai"),
    Genre("Historical", "historical"),
    Genre("Horror", "horror"),
    Genre("Incest", "incest"),
    Genre("Isekai", "isekai"),
    Genre("Josei", "josei"),
    Genre("Magic", "magic"),
    Genre("Manhwa", "manhwa"),
    Genre("Martial Arts", "martial-arts"),
    Genre("Mature", "mature"),
    Genre("Military", "military"),
    Genre("Monster Girls", "monster-girls"),
    Genre("Mystery", "mystery"),
    Genre("NTR", "ntr"),
    Genre("Office Workers", "office-workers"),
    Genre("Psychological", "psychological"),
    Genre("Raw", "raw"),
    Genre("Reincarnation", "reincarnation"),
    Genre("Revenge", "revenge"),
    Genre("Romance", "romance"),
    Genre("School Life", "school-life"),
    Genre("Sci-Fi", "sci-fi"),
    Genre("Seinen", "seinen"),
    Genre("Shoujo", "shoujo"),
    Genre("Shounen", "shounen"),
    Genre("Slice of Life", "slice-of-life"),
    Genre("Smut", "smut"),
    Genre("Sports", "sports"),
    Genre("Supernatural", "supernatural"),
    Genre("Thriller", "thriller"),
    Genre("Tragedy", "tragedy"),
    Genre("Uncensored", "uncensored"),
    Genre("Vanilla", "vanilla"),
    Genre("Yaoi", "yaoi"),
    Genre("Yuri", "yuri"),
)
