package eu.kanade.tachiyomi.extension.es.skymangas

import eu.kanade.tachiyomi.source.model.Filter

// Values taken from https://api.skymangas.com/api/v1/manhuas/filters. The API only
// understands the numeric ids of genres and tags, their slugs return no results.

class SortFilter :
    Filter.Select<String>(
        "Ordenar",
        arrayOf("Popular", "Más reciente", "Actualizado", "Mejor valorado", "Más seguidos", "Más capítulos", "A-Z"),
    ) {
    val value: String
        get() = arrayOf("popular", "latest", "updated", "rating", "follows", "chapters", "alpha")[state]
}

class TypeFilter :
    Filter.Select<String>(
        "Tipo",
        arrayOf("Cualquiera", "Manhua", "Manhwa", "Manga", "Manfra", "OEL", "Otro"),
    )

class StatusFilter :
    Filter.Select<String>(
        "Estado",
        arrayOf("Cualquiera", "En emisión", "Completado", "En pausa", "Cancelado", "Próximamente"),
    )

class DemographicFilter :
    Filter.Select<String>(
        "Demográfica",
        arrayOf("Cualquiera", "Shounen", "Shoujo", "Seinen", "Josei", "Kodomo", "Ninguna"),
    )

class AuthorFilter : Filter.Text("Autor")

class GenreCheckBox(name: String, val id: Int) : Filter.CheckBox(name)

class GenreFilter : Filter.Group<GenreCheckBox>("Géneros", GENRES.map { (name, id) -> GenreCheckBox(name, id) })

class TagCheckBox(name: String, val id: Int) : Filter.CheckBox(name)

class TagFilter : Filter.Group<TagCheckBox>("Tags", TAGS.map { (name, id) -> TagCheckBox(name, id) })

private val GENRES = listOf(
    "Acción" to 1,
    "Artes Marciales" to 13,
    "Aventura" to 2,
    "BL" to 29,
    "Chicas Mágicas" to 32,
    "Comedia" to 3,
    "Crime" to 31,
    "Cultivación" to 23,
    "Deportes" to 11,
    "Drama" to 4,
    "Escolar" to 18,
    "Fantasía" to 5,
    "Filosófico" to 34,
    "GL" to 30,
    "Harem" to 17,
    "Histórico" to 19,
    "Horror" to 8,
    "Isekai" to 16,
    "Mecha" to 22,
    "Médico" to 33,
    "Militar" to 21,
    "Misterio" to 9,
    "Psicológico" to 20,
    "Reencarnación" to 14,
    "Romance" to 6,
    "Sci-Fi" to 7,
    "Sistema" to 15,
    "Slice of Life" to 10,
    "Sobrenatural" to 12,
    "Superhéroes" to 35,
    "Suspenso" to 37,
    "Thriller" to 36,
    "Tragedia" to 38,
    "Wuxia" to 24,
    "Xianxia" to 25,
    "Xuanhuan" to 26,
)

private val TAGS = listOf(
    "Full Color" to 1,
    "Long Strip" to 2,
    "Romance escolar" to 36,
    "Romance" to 19,
    "Necromancer" to 13,
    "Harem" to 18,
    "Adaptación Web Novel" to 3,
    "Magic" to 15,
    "Monsters" to 12,
    "Villainess" to 9,
    "Revenge" to 6,
    "Regresión" to 5,
    "Sword" to 14,
    "OP MC" to 4,
    "Dungeons" to 8,
    "Dungeon" to 22,
    "Viaje en el Tiempo" to 17,
    "Adaptación de novela" to 42,
    "Apocalipsis" to 21,
    "Monstruos" to 35,
    "Supervivencia" to 27,
    "Academia" to 20,
    "CEO" to 40,
    "Enemies to Lovers" to 37,
    "Evolución" to 34,
    "Gates" to 11,
    "Hunter" to 23,
    "Juego VR" to 41,
    "Matrimonio contractual" to 38,
    "Murim" to 10,
    "Nigromante" to 24,
    "Nobleza" to 39,
    "Protagonista OP" to 32,
    "Regresión" to 25,
    "Retornado" to 26,
    "Torre" to 28,
    "Tower" to 7,
    "Transmigración" to 29,
    "Villana" to 31,
    "Villano" to 30,
    "Zombis" to 33,
)
