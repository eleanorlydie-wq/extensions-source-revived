package eu.kanade.tachiyomi.extension.fr.mangasoriginesfr

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Select<String>("Trier par", arrayOf("Récents", "Populaires", "Mieux notés", "De A à Z")) {
    val comparator get() = when (state) {
        0 -> RECENT
        1 -> POPULAR
        2 -> compareByDescending<Entry> { it.rating }.thenByDescending { it.views }
        else -> compareBy { it.title.toSearchKey() }
    }

    companion object {
        val RECENT = compareByDescending<Entry> { it.updatedAt }
        val POPULAR = compareByDescending<Entry> { it.weekViews }.thenByDescending { it.views }
    }
}

class StatusFilter : Filter.Select<String>("Statut", arrayOf("Tous", "En cours", "Terminés")) {
    fun matches(entry: Entry) = state == 0 || entry.completed == (state == 2)
}

class TypeCheckBox(name: String, val type: String) : Filter.CheckBox(name)

class TypeFilter :
    Filter.Group<TypeCheckBox>(
        "Type",
        listOf(
            TypeCheckBox("Manga", "manga"),
            TypeCheckBox("Manhwa", "manhwa"),
            TypeCheckBox("Manhua", "manhua"),
        ),
    ) {
    fun matches(entry: Entry) = state.none { it.state } || state.any { it.state && it.type == entry.type }
}

class GenreTriState(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter : Filter.Group<GenreTriState>("Genres", GENRES.map { GenreTriState(it.first, it.second) }) {
    fun matches(entry: Entry) = state.all {
        when (it.state) {
            TriState.STATE_INCLUDE -> it.slug in entry.genres
            TriState.STATE_EXCLUDE -> it.slug !in entry.genres
            else -> true
        }
    }
}

private val GENRES = listOf(
    "Action" to "action",
    "Adventure" to "adventure",
    "Amitié" to "amitie",
    "Amour" to "amour",
    "Art Martiaux" to "art-martiaux",
    "Aventure" to "aventure",
    "BL" to "bl",
    "Combat" to "combat",
    "Comédie" to "comedie",
    "Comedy" to "comedy",
    "Dark Fantasy" to "dark-fantasy",
    "Démon" to "demon",
    "Drama" to "drama",
    "Drame" to "drame",
    "Dystopie" to "dystopie",
    "Ecchi" to "ecchi",
    "École" to "ecole",
    "Erotique" to "erotique",
    "Fantastique" to "fantastique",
    "Fantasy" to "fantasy",
    "Guerre" to "guerre",
    "Harem" to "harem",
    "Historique" to "historique",
    "Horreur" to "horreur",
    "Isekai" to "isekai",
    "Jeu" to "jeu",
    "Josei" to "josei",
    "Magie" to "magie",
    "Malédiction" to "malediction",
    "Mature" to "mature",
    "Moderne" to "moderne",
    "Mort" to "mort",
    "Murim" to "murim",
    "Musique" to "musique",
    "Mystère" to "mystere",
    "Post-Apo" to "post-apo",
    "Prison" to "prison",
    "Psychologique" to "psychologique",
    "Régression" to "regression",
    "Réincarnation" to "reincarnation",
    "Religion" to "religion",
    "Returner" to "returner",
    "Romance" to "romance",
    "School life" to "school-life",
    "Sci-fi" to "sci-fi",
    "Seinen" to "seinen",
    "Shojo" to "shojo",
    "Shonen" to "shonen",
    "Slice of Life" to "slice-of-life",
    "Société" to "societe",
    "Sorcellerie" to "sorcellerie",
    "Sport" to "sport",
    "Steampunk" to "steampunk",
    "Supernaturel" to "supernaturel",
    "Surnaturel" to "surnaturel",
    "Tragédie" to "tragedie",
    "Vengeance" to "vengeance",
    "Webcomic" to "webcomic",
    "Yuri" to "yuri",
)
