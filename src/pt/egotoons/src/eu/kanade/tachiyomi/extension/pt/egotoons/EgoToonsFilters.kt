package eu.kanade.tachiyomi.extension.pt.egotoons

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter : Filter.Select<String>("Ordenar por", sortList.map { it.first }.toTypedArray()) {
    val selected get() = sortList[state].second
}

class TagFilter : Filter.Group<TagCheckBox>("Tags", tagsList.map { TagCheckBox(it.first, it.second) })

class TagCheckBox(name: String, val id: Int) : Filter.CheckBox(name)

private val sortList = listOf(
    "Mais recentes" to "recentes",
    "Mais populares" to "populares",
    "A-Z" to "alfabetica",
)

private val tagsList = listOf(
    "Adulto" to 45,
    "Apocalipse" to 10,
    "Apocalíptico" to 40,
    "Artes Marciais" to 4,
    "Aventura" to 2,
    "Ação" to 1,
    "Comédia" to 13,
    "Crime" to 16,
    "Culinaria" to 48,
    "Cultivo" to 29,
    "Demônios" to 26,
    "Drama" to 5,
    "Dungeon" to 28,
    "Escolar" to 34,
    "Esportes" to 38,
    "Fantasia" to 3,
    "Ficção Científica" to 41,
    "Finalizado" to 44,
    "Harém" to 25,
    "Histórico" to 6,
    "Horror" to 19,
    "Isekai" to 27,
    "Jogo" to 50,
    "Jogos" to 11,
    "Josei" to 56,
    "Luta" to 7,
    "Magia" to 8,
    "Manhwa" to 9,
    "Mistério" to 35,
    "Moderno" to 18,
    "Monstros" to 24,
    "Murim" to 23,
    "Progressão de Poder" to 51,
    "Psicológico" to 46,
    "Pós Apocalíptico" to 30,
    "Reencarnação" to 20,
    "Regressão" to 49,
    "Romance" to 15,
    "Sci-Fi" to 42,
    "Shoujo" to 43,
    "Shounen" to 21,
    "Sistema" to 12,
    "Slice of Life" to 39,
    "Sobrenatural" to 22,
    "Super Poderes" to 31,
    "SuperPoder" to 36,
    "Suspense" to 47,
    "Terror" to 37,
    "Tragédia" to 32,
    "Vida escolar" to 33,
    "Vingança" to 55,
    "Yuri" to 57,
    "autoconhecimento" to 53,
    "crescimento-pessoal" to 52,
    "manhua" to 14,
    "máfia" to 17,
    "superação" to 54,
)
