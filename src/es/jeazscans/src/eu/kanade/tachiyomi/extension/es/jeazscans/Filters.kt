package eu.kanade.tachiyomi.extension.es.jeazscans

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(name: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(name, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class SortFilter :
    UriPartFilter(
        "Ordenar por",
        arrayOf(
            "Últimos actualizados" to "actualizado",
            "Más vistos" to "vistas",
            "Más votados" to "votos",
            "Más nuevos" to "nuevo",
            "Más antiguos" to "viejo",
            "A-Z" to "az",
            "Z-A" to "za",
        ),
    )

class TypeFilter :
    UriPartFilter(
        "Tipo",
        arrayOf(
            "Todos" to "",
            "Manhua" to "manhua",
            "Manhwa" to "manhwa",
            "Manga" to "manga",
        ),
    )

class StatusFilter :
    UriPartFilter(
        "Estado",
        arrayOf(
            "Todos" to "",
            "En emisión" to "emision",
            "Finalizado" to "finalizado",
            "Pausado" to "pausado",
            "Hiatus" to "hiatus",
        ),
    )

class Genre(name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<String>) : Filter.Group<Genre>("Géneros", genres.map { Genre(it) })
