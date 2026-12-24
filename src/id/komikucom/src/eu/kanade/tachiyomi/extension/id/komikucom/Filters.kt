package eu.kanade.tachiyomi.extension.id.komikucom

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriFilter {
    fun addToUri(builder: HttpUrl.Builder)
}

abstract class SelectFilter(
    name: String,
    private val param: String,
    private val options: Array<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) builder.addQueryParameter(param, value)
    }
}

class SortFilter :
    SelectFilter(
        "Sort by",
        "sort",
        arrayOf(
            "Popular" to "popular",
            "Update Terbaru" to "update",
            "Rating" to "rating",
            "A-Z" to "az",
            "Terbaru Rilis" to "newest",
        ),
    ) {
    override fun addToUri(builder: HttpUrl.Builder) {
        super.addToUri(builder)
        // The site sorts descending by default
        if (state == 3) builder.addQueryParameter("order", "asc")
    }
}

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        arrayOf(
            "Semua" to "",
            "Ongoing" to "Ongoing",
            "Completed" to "Completed",
            "Hiatus" to "Hiatus",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        "type",
        arrayOf(
            "Semua" to "",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
            "Manga" to "Manga",
        ),
    )

// The site only finds the complete name
class AuthorFilter :
    Filter.Text("Author (full name)"),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        if (state.isNotBlank()) builder.addQueryParameter("author", state.trim())
    }
}

class Genre(name: String) : Filter.CheckBox(name)

class GenreFilter :
    Filter.Group<Genre>(
        "Genre",
        GENRES.map(::Genre),
    ),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        // The site only reads the first "genres" parameter, several genres have to share it
        val genres = state.filter { it.state }.joinToString(",") { it.name }
        if (genres.isNotEmpty()) builder.addQueryParameter("genres", genres)
    }
}

private val GENRES = arrayOf(
    "4-Koma",
    "Action",
    "Action Adventure Fantasy",
    "Adaptation",
    "Adult",
    "Adventure",
    "apocalypse",
    "Comedy",
    "Cooking",
    "Crime",
    "Demon",
    "Drama",
    "Ecchi",
    "Fantasy",
    "Game",
    "Gender bender",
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
    "Monsters",
    "murim",
    "Music",
    "Mystery",
    "One-Shot",
    "Police",
    "Psychological",
    "Regression",
    "Reincarnation",
    "Revenge",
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
    "Superhero",
    "Supernatural",
    "Survival",
    "System",
    "Thriller",
    "Tragedy",
    "Vampire",
    "Webtoons",
    "Wuxia",
    "Yuri",
)
