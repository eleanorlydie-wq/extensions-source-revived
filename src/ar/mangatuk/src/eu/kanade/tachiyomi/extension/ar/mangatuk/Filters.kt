package eu.kanade.tachiyomi.extension.ar.mangatuk

import eu.kanade.tachiyomi.source.model.Filter

abstract class SelectFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class SortFilter : SelectFilter("ترتيب حسب", sortOptions)

class StatusFilter : SelectFilter("الحالة", statusOptions)

private val sortOptions = listOf(
    "الأكثر شعبية" to "popular",
    "الرائج" to "trending",
    "آخر التحديثات" to "latest_updates",
    "الأحدث" to "latest",
    "أبجدي" to "alphabetical",
    "التقييم" to "rating",
)

private val statusOptions = listOf(
    "الكل" to "",
    "مستمر" to "ongoing",
    "مكتمل" to "completed",
    "متوقف" to "hiatus",
    "ملغي" to "cancelled",
)
