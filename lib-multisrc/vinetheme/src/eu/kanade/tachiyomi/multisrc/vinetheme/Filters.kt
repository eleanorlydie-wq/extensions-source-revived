package eu.kanade.tachiyomi.multisrc.vinetheme

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

typealias Options = List<Pair<String, String>>

interface UrlPartFilter {
    fun addUrlParameter(url: HttpUrl.Builder)
}

class SelectFilter(
    name: String,
    private val param: String,
    private val options: Options,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlPartFilter {
    override fun addUrlParameter(url: HttpUrl.Builder) {
        url.addQueryParameter(param, options[state].second)
    }
}

class CheckBoxFilter(name: String, val value: String) : Filter.CheckBox(name)

class CheckBoxGroup(
    name: String,
    private val param: String,
    options: Options,
) : Filter.Group<CheckBoxFilter>(name, options.map { CheckBoxFilter(it.first, it.second) }),
    UrlPartFilter {
    override fun addUrlParameter(url: HttpUrl.Builder) {
        val checked = state.filter { it.state }
        if (checked.isNotEmpty()) url.addQueryParameter(param, checked.joinToString(",") { it.value })
    }
}

class TriStateFilter(name: String, val value: String) : Filter.TriState(name)

class TriStateGroup(
    name: String,
    private val param: String,
    options: Options,
) : Filter.Group<TriStateFilter>(name, options.map { TriStateFilter(it.first, it.second) }),
    UrlPartFilter {
    override fun addUrlParameter(url: HttpUrl.Builder) {
        val included = state.filter { it.isIncluded() }
        val excluded = state.filter { it.isExcluded() }
        if (included.isNotEmpty()) url.addQueryParameter(param, included.joinToString(",") { it.value })
        if (excluded.isNotEmpty()) url.addQueryParameter("ex$param", excluded.joinToString(",") { it.value })
    }
}

internal val sortOptions: Options = listOf(
    "Recently Updated" to "updated",
    "Most Bookmarked" to "popular",
    "Most Viewed" to "views",
    "Longest" to "longest",
    "Trending" to "trending",
    "Top Rated" to "rating",
    "Newest" to "newest",
)

internal val typeOptions: Options = listOf(
    "Manhwa" to "Manhwa",
    "Manhua" to "Manhua",
    "Manga" to "Manga",
    "Webtoon" to "Webtoon",
)

internal val statusOptions: Options = listOf(
    "Ongoing" to "Ongoing",
    "Completed" to "Completed",
    "Hiatus" to "Hiatus",
    "Dropped" to "Dropped",
    "Discontinued" to "Discontinued",
    "Upcoming" to "Upcoming",
)

internal val originOptions: Options = listOf(
    "Korean" to "KOREAN",
    "Japanese" to "JAPANESE",
    "Chinese" to "CHINESE",
    "Other" to "OTHER",
)
