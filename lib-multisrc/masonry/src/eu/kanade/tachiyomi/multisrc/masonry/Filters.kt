package eu.kanade.tachiyomi.multisrc.masonry

import eu.kanade.tachiyomi.source.model.Filter

abstract class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(
    name,
    options.map { it.first }.toTypedArray(),
) {
    val selected get() = options[state].second
}

class SortFilter : SelectFilter("Sort by", sortFilterOptions)

private val sortFilterOptions = listOf(
    Pair("Popular", "popular"),
    Pair("Newest", "newest"),
)

class TagFilter(options: List<Pair<String, String>>) : SelectFilter("Tags", options)
