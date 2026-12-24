package eu.kanade.tachiyomi.multisrc.keyoapp

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

internal class FilterGroup(
    val name: String,
    val param: String,
    options: List<Pair<String, String>>,
) {
    val options = options.filterNot { (name) -> Keyoapp.BLOCKED_CONTENT.containsMatchIn(name) }
}

internal interface UrlFilter {
    fun addTo(builder: HttpUrl.Builder)
}

internal class SelectFilter(private val group: FilterGroup) :
    Filter.Select<String>(group.name, group.options.map { it.first }.toTypedArray()),
    UrlFilter {

    override fun addTo(builder: HttpUrl.Builder) {
        val value = group.options[state].second
        if (value.isNotEmpty()) builder.addQueryParameter(group.param, value)
    }
}

internal class MultiSelectFilter(private val group: FilterGroup) :
    Filter.Group<Keyoapp.Genre>(group.name, group.options.map { (name, value) -> Keyoapp.Genre(name, value) }),
    UrlFilter {

    override fun addTo(builder: HttpUrl.Builder) {
        state.filter { it.state }.forEach { builder.addQueryParameter(group.param, it.id) }
    }
}
