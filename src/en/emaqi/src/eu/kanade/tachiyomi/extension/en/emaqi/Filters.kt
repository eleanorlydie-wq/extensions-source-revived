package eu.kanade.tachiyomi.extension.en.emaqi

import eu.kanade.tachiyomi.source.model.Filter

class GenreFilter :
    SelectFilter(
        "Genres",
        arrayOf(
            Pair("All", ""),
            Pair("Isekai", "isekai"),
            Pair("Fantasy", "fantasy"),
            Pair("Action", "action"),
            Pair("Romance", "romance"),
            Pair("Boys Love", "boys-love"),
            Pair("Yuri", "yuri"),
            Pair("Rom-Com", "rom-com"),
            Pair("Adventure", "adventure"),
            Pair("Sports", "sports"),
            Pair("Horror", "horror"),
            Pair("Psychological", "psychological"),
            Pair("Slice of Life", "slice-of-life"),
            Pair("Suspense", "suspense"),
            Pair("Comedy", "comedy"),
            Pair("Sci-Fi", "sci-fi"),
            Pair("Drama", "drama"),
            Pair("Dark Drama", "dark-drama"),
            Pair("Mystery", "mystery"),
            Pair("Death Game", "death-game"),
            Pair("Military", "military"),
            Pair("Survival", "survival"),
            Pair("Showbiz", "showbiz"),
            Pair("Cooking & Gourmet", "cooking-gourmet"),
            Pair("Pets & Animals", "pets-animals"),
            Pair("Job / Work", "job-work"),
            Pair("Creative Arts", "creative-arts"),
            Pair("Historical Japan", "historical-japan"),
            Pair("Hospital", "hospital"),
            Pair("Free One-Shot", "free-one-shot"),
        ),
    )

open class SelectFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    val value: String
        get() = vals[state].second
}
