package eu.kanade.tachiyomi.extension.id.komikcast

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriQueryFilter {
    fun addToQuery(builder: HttpUrl.Builder)
}

open class UriPartFilter(
    name: String,
    private val field: String,
    private val vals: Array<Pair<String, String>>,
    private val default: String = "",
) : Filter.Select<String>(
    name,
    vals.map { it.first }.toTypedArray(),
    vals.indexOfFirst { it.second == default }.takeIf { it != -1 } ?: 0,
),
    UriQueryFilter {
    override fun addToQuery(builder: HttpUrl.Builder) {
        val selected = vals[state].second
        if (selected.isNotEmpty()) {
            builder.addQueryParameter(field, selected)
        }
    }
}

open class UriMultiSelectOption(name: String) : Filter.CheckBox(name)

open class UriMultiSelectFilter(
    name: String,
    private val field: String,
    options: Array<String>,
) : Filter.Group<UriMultiSelectOption>(
    name,
    options.map { UriMultiSelectOption(it) },
),
    UriQueryFilter {
    override fun addToQuery(builder: HttpUrl.Builder) {
        val selected = state.filter { it.state }.joinToString(",") { it.name.lowercase() }
        if (selected.isNotEmpty()) {
            builder.addQueryParameter(field, selected)
        }
    }
}

class SortFilter :
    UriPartFilter(
        "Sort",
        "sort",
        arrayOf(
            Pair("Popular", "popular"),
            Pair("Terbaru", "new"),
            Pair("Rating", "rating"),
            Pair("A-Z", "az"),
        ),
    )

class StatusFilter :
    UriPartFilter(
        "Status",
        "status",
        arrayOf(
            Pair("Any", ""),
            Pair("On Going", "ongoing"),
            Pair("Completed", "completed"),
            Pair("Hiatus", "hiatus"),
            Pair("Cancelled", "cancelled"),
        ),
    )

class FormatFilter :
    UriPartFilter(
        "Format",
        "format",
        arrayOf(
            Pair("Any", ""),
            Pair("Manga", "manga"),
            Pair("Manhwa", "manhwa"),
            Pair("Manhua", "manhua"),
            Pair("Webtoon", "webtoon"),
        ),
    )

class TypeFilter :
    UriPartFilter(
        "Type",
        "type",
        arrayOf(
            Pair("Any", ""),
            Pair("Project", "project"),
            Pair("Mirror", "mirror"),
        ),
    )

class GenreFilter :
    UriMultiSelectFilter(
        "Genre",
        "genre",
        arrayOf(
            "4-Koma",
            "Action",
            "Adult",
            "Adventure",
            "Comedy",
            "Cooking",
            "Demons",
            "Drama",
            "Ecchi",
            "Fantasy",
            "Game",
            "Gender Bender",
            "Gore",
            "Harem",
            "Historical",
            "Horror",
            "Isekai",
            "Josei",
            "Magic",
            "Martial Arts",
            "Mature",
            "Mecha",
            "Medical",
            "Military",
            "Music",
            "Mystery",
            "One-Shot",
            "Police",
            "Psychological",
            "Reincarnation",
            "Romance",
            "School",
            "School Life",
            "Sci-Fi",
            "Seinen",
            "Shoujo",
            "Shoujo Ai",
            "Shounen",
            "Shounen Ai",
            "Slice of Life",
            "Sports",
            "Super Power",
            "Supernatural",
            "Thriller",
            "Tragedy",
            "Vampire",
            "Webtoons",
            "Yuri",
        ),
    )
