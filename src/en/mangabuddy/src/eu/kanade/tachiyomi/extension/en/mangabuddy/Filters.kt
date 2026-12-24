package eu.kanade.tachiyomi.extension.en.mangabuddy

import eu.kanade.tachiyomi.source.model.Filter

class Genre(name: String, val value: String, state: Int = STATE_IGNORE) : Filter.TriState(name, state)
class GenreList(genres: List<Genre>) : Filter.Group<Genre>("Genres", genres)

class AuthorFilter : Filter.Text("Author")
class MinChapterFilter : Filter.Text("Min Chapters")

open class SelectFilter(
    displayName: String,
    private val vals: Array<Pair<String, String>>,
    defaultValue: Int = 0,
) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray(), defaultValue) {
    val selected: String
        get() = vals[state].second
}

class SortFilter :
    SelectFilter(
        "Sort By",
        arrayOf(
            Pair("Best Match", ""),
            Pair("Latest Updated", "latest"),
            Pair("Recently Added", "newest"),
            Pair("Most Followed", "popular"),
            Pair("Highest Rating", "rating"),
            Pair("Most Viewed: Today", "views_today"),
            Pair("Most Viewed: 7 Days", "views_7days"),
            Pair("Most Viewed: 30 Days", "views_30days"),
            Pair("Most Viewed: All Time", "views"),
            Pair("Most Chapters", "chapters"),
        ),
    )

class ContentRatingFilter :
    SelectFilter(
        "Content Rating",
        arrayOf(
            Pair("Any", ""),
            Pair("Safe", "safe"),
            Pair("Suggestive", "suggestive"),
            Pair("Erotica", "erotica"),
            Pair("Pornographic", "pornographic"),
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        arrayOf(
            Pair("Any", ""),
            Pair("Ongoing", "ongoing"),
            Pair("Completed", "completed"),
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        arrayOf(
            Pair("Any", ""),
            Pair("Manga", "manga"),
            Pair("Manhwa", "manhwa"),
            Pair("Manhua", "manhua"),
        ),
    )

class DemographicFilter :
    SelectFilter(
        "Demographics",
        arrayOf(
            Pair("Any", ""),
            Pair("Boy (Shounen + Seinen)", "shounen,seinen"),
            Pair("Girl (Shoujo + Josei)", "shoujo,josei"),
            Pair("Shounen", "shounen"),
            Pair("Shoujo", "shoujo"),
            Pair("Seinen", "seinen"),
            Pair("Josei", "josei"),
        ),
    )

fun getGenreList(blacklist: Set<String> = emptySet()) = listOf(
    Pair("Action", "action"),
    Pair("Adaptation", "adaptation"),
    Pair("Adult", "adult"),
    Pair("Adventure", "adventure"),
    Pair("Anthology", "anthology"),
    Pair("Boys Love", "boys-love"),
    Pair("Comedy", "comedy"),
    Pair("Comic", "comic"),
    Pair("Cooking", "cooking"),
    Pair("Demons", "demons"),
    Pair("Doujinshi", "doujinshi"),
    Pair("Drama", "drama"),
    Pair("Ecchi", "ecchi"),
    Pair("Fantasy", "fantasy"),
    Pair("Full Color", "full-color"),
    Pair("Game", "game"),
    Pair("Gender Bender", "gender-bender"),
    Pair("Ghosts", "ghosts"),
    Pair("Harem", "harem"),
    Pair("Hentai", "hentai"),
    Pair("Historical", "historical"),
    Pair("Horror", "horror"),
    Pair("Isekai", "isekai"),
    Pair("Josei", "josei"),
    Pair("Long Strip", "long-strip"),
    Pair("Magic", "magic"),
    Pair("Manga", "manga"),
    Pair("Manhua", "manhua"),
    Pair("Manhwa", "manhwa"),
    Pair("Martial Arts", "martial-arts"),
    Pair("Mature", "mature"),
    Pair("Mecha", "mecha"),
    Pair("Medical", "medical"),
    Pair("Military", "military"),
    Pair("Monster", "monster"),
    Pair("Monster Girls", "monster-girls"),
    Pair("Monsters", "monsters"),
    Pair("Music", "music"),
    Pair("Mystery", "mystery"),
    Pair("Office Workers", "office-workers"),
    Pair("One Shot", "one-shot"),
    Pair("Police", "police"),
    Pair("Psychological", "psychological"),
    Pair("Reincarnation", "reincarnation"),
    Pair("Romance", "romance"),
    Pair("School Life", "school-life"),
    Pair("Sci-Fi", "sci-fi"),
    Pair("Science Fiction", "science-fiction"),
    Pair("Shoujo", "shoujo"),
    Pair("Shoujo Ai", "shoujo-ai"),
    Pair("Shounen", "shounen"),
    Pair("Shounen Ai", "shounen-ai"),
    Pair("Slice Of Life", "slice-of-life"),
    Pair("Smut", "smut"),
    Pair("Soft Yaoi", "soft-yaoi"),
    Pair("Sports", "sports"),
    Pair("Super Power", "super-power"),
    Pair("Superhero", "superhero"),
    Pair("Supernatural", "supernatural"),
    Pair("Thriller", "thriller"),
    Pair("Time Travel", "time-travel"),
    Pair("Tragedy", "tragedy"),
    Pair("Vampire", "vampire"),
    Pair("Vampires", "vampires"),
    Pair("Video Games", "video-games"),
    Pair("Villainess", "villainess"),
    Pair("Web Comic", "web-comic"),
    Pair("Webtoons", "webtoons"),
    Pair("Yaoi", "yaoi"),
    Pair("Yuri", "yuri"),
    Pair("Zombies", "zombies"),
).map { (name, value) ->
    Genre(name, value, if (value in blacklist) Filter.TriState.STATE_EXCLUDE else Filter.TriState.STATE_IGNORE)
}
