package eu.kanade.tachiyomi.extension.ja.klto9

import eu.kanade.tachiyomi.source.model.Filter

class Genre(name: String, val slug: String) : Filter.TriState(name)
class GenreFilter(genres: List<Genre>) : Filter.Group<Genre>("Genres", genres)
class StatusFilter : Filter.Select<String>("Status", STATUS_VALUES.map { it.first }.toTypedArray())
class AuthorFilter : Filter.Text("Author")
class GroupFilter : Filter.Text("Scanlation Group")
class SortFilter : Filter.Sort("Sort by", SORT_VALUES.map { it.first }.toTypedArray(), Selection(1, false))

val STATUS_VALUES = arrayOf(
    Pair("Anything", ""),
    Pair("Translating", "2"),
    Pair("Complete", "1"),
    Pair("Pause", "3"),
)

val SORT_VALUES = arrayOf(
    Pair("Name", "name"),
    Pair("Most Views", "views"),
    Pair("Last update", "last_update"),
)

fun getGenresList() = listOf(
    Genre("Action", "action"),
    Genre("Adult", "adult"),
    Genre("Adventure", "adventure"),
    Genre("Comedy", "comedy"),
    Genre("Demons", "demons"),
    Genre("Drama", "drama"),
    Genre("Ecchi", "ecchi"),
    Genre("Fantasy", "fantasy"),
    Genre("Gender Bender", "gender-bender"),
    Genre("Harem", "harem"),
    Genre("Historical", "historical"),
    Genre("Horror", "horror"),
    Genre("Isekai", "isekai"),
    Genre("Josei", "josei"),
    Genre("Magic", "magic"),
    Genre("Mature", "mature"),
    Genre("Mecha", "mecha"),
    Genre("Mystery", "mystery"),
    Genre("Psychological", "psychological"),
    Genre("Romance", "romance"),
    Genre("School Life", "school-life"),
    Genre("Sci-fi", "sci-fi"),
    Genre("Seinen", "seinen"),
    Genre("Shoujo", "shoujo"),
    Genre("Shounen", "shounen"),
    Genre("Shounen Ai", "shounen-ai"),
    Genre("Slice of Life", "slice-of-life"),
    Genre("Smut", "smut"),
    Genre("Sports", "sports"),
    Genre("Super Power", "super-power"),
    Genre("Supernatural", "supernatural"),
    Genre("Tragedy", "tragedy"),
    Genre("Yaoi", "yaoi"),
    Genre("Yuri", "yuri"),
)
