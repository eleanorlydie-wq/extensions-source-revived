package eu.kanade.tachiyomi.extension.id.mgkomik

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(
    name: String,
    val param: String,
    private val options: Array<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class OrderFilter :
    SelectFilter(
        "Urutkan",
        "order",
        arrayOf(
            "Update Terbaru" to "latest",
            "Trending" to "trending",
            "Paling Dilihat" to "views",
            "Rating" to "rating",
            "Chapter Terbanyak" to "chapters",
            "Baru Ditambahkan" to "new",
            "A-Z" to "alphabet",
            "Z-A" to "za",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        arrayOf(
            "Semua" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
        ),
    )

class GenreModeFilter :
    SelectFilter(
        "Mode genre",
        "op",
        arrayOf(
            "Salah satu genre" to "or",
            "Semua genre" to "and",
        ),
    )

class TypeCheckBox(name: String, val value: String) : Filter.CheckBox(name)

class TypeFilter :
    Filter.Group<TypeCheckBox>(
        "Tipe",
        listOf(
            TypeCheckBox("Manga", "manga"),
            TypeCheckBox("Manhwa", "manhwa"),
            TypeCheckBox("Manhua", "manhua"),
        ),
    )

class GenreTriState(name: String, val value: String) : Filter.TriState(name)

class GenreFilter :
    Filter.Group<GenreTriState>(
        "Genre",
        GENRES.map { GenreTriState(it.first, it.second) },
    )

private val GENRES = listOf(
    "4-Koma" to "4-koma",
    "Action" to "action",
    "Adaptation" to "adaptation",
    "Adult" to "adult",
    "Adventure" to "adventure",
    "Animals" to "animals",
    "Apocalypse" to "apocalypse",
    "Childhood Friends" to "childhood-friends",
    "Comedy" to "comedy",
    "Cooking" to "cooking",
    "Crime" to "crime",
    "Demon" to "demon",
    "Demons" to "demons",
    "Drama" to "drama",
    "Dungeons" to "dungeons",
    "Ecchi" to "ecchi",
    "Fantasy" to "fantasy",
    "Fight" to "fight",
    "Fighting" to "fighting",
    "Full Color" to "full-color",
    "Game" to "game",
    "Gender Bender" to "gender-bender",
    "Gore" to "gore",
    "Harem" to "harem",
    "Historical" to "historical",
    "Horror" to "horror",
    "Isekai" to "isekai",
    "Josei" to "josei",
    "Josei(W)" to "joseiw",
    "Kids" to "kids",
    "Magic" to "magic",
    "Mangatoon" to "mangatoon",
    "Martial Arts" to "martial-arts",
    "Mature" to "mature",
    "Mecha" to "mecha",
    "Medical" to "medical",
    "Military" to "military",
    "Modern" to "modern",
    "Monsters" to "monsters",
    "Murim" to "murim",
    "Music" to "music",
    "Mystery" to "mystery",
    "Office Workers" to "office-workers",
    "One-Shot" to "one-shot",
    "Overpowered" to "overpowered",
    "Police" to "police",
    "Psychological" to "psychological",
    "Regression" to "regression",
    "Reincarnation" to "reincarnation",
    "Revenge" to "revenge",
    "Reverse Harem" to "reverse-harem",
    "Rofan" to "rofan",
    "Romance" to "romance",
    "Royal family" to "royal-family",
    "School" to "school",
    "School Life" to "school-life",
    "Sci-fi" to "sci-fi",
    "Seinen" to "seinen",
    "Shoujo" to "shoujo",
    "Shoujo Ai" to "shoujo-ai",
    "Shoujo AI" to "shouai",
    "Shoujo(G)" to "shoujog",
    "Shounen" to "shounen",
    "Slice of Life" to "slice-of-life",
    "Smut" to "smut",
    "Sports" to "sports",
    "Super Power" to "super-power",
    "Superhero" to "superhero",
    "Supernatural" to "supernatural",
    "Survival" to "survival",
    "System" to "system",
    "Thriller" to "thriller",
    "Time Travel" to "time-travel",
    "Tower" to "tower",
    "Tragedy" to "tragedy",
    "Transmigration" to "transmigration",
    "Vampire" to "vampire",
    "Villainess" to "villainess",
    "Violence" to "violence",
    "War" to "war",
    "Webtoon" to "webtoon",
    "Webtoons" to "webtoons",
    "Wuxia" to "wuxia",
    "Yuri" to "yuri",
)
