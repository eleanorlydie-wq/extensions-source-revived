package eu.kanade.tachiyomi.extension.ar.mangaswat

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

internal interface UrlFilter {
    fun addToUrl(builder: HttpUrl.Builder)
}

internal class SortFilter :
    Filter.Sort("الترتيب حسب", options.map { it.first }.toTypedArray(), Selection(0, false)),
    UrlFilter {
    override fun addToUrl(builder: HttpUrl.Builder) {
        val selection = state ?: return
        val field = options[selection.index].second
        builder.addQueryParameter("order_by", if (selection.ascending) field else "-$field")
    }

    companion object {
        private val options = listOf(
            "المتابعين" to "followers_count",
            "المشاهدات" to "views_count",
            "التقييم" to "rating",
            "عدد الفصول" to "chapters_count",
            "تاريخ الإضافة" to "created_at",
            "الاسم" to "title",
        )
    }
}

internal class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

internal abstract class CheckBoxGroup(name: String, private val param: String, options: List<Pair<String, String>>) :
    Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }),
    UrlFilter {
    override fun addToUrl(builder: HttpUrl.Builder) {
        state.filter { it.state }.forEach { builder.addQueryParameter(param, it.value) }
    }
}

internal class TypeFilter :
    CheckBoxGroup(
        "النوع",
        "type",
        listOf(
            "مانهوا كوري" to "131",
            "مانها صيني" to "132",
            "مانجا ياباني" to "133",
            "ياباني ملون" to "136",
            "كوميكس" to "134",
            "ويبتون انجليزي" to "137",
        ),
    )

internal class StatusFilter :
    CheckBoxGroup(
        "الحالة",
        "status",
        listOf(
            "مستمر" to "79",
            "مكتمل" to "80",
            "متوقف مؤقت" to "81",
        ),
    )

internal class GenreFilter :
    Filter.Select<String>("التصنيف", options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(builder: HttpUrl.Builder) {
        if (state > 0) builder.addQueryParameter("genres", options[state].second)
    }

    companion object {
        private val options = listOf(
            "الكل" to "",
            "أكشن" to "32",
            "مغامرات" to "14",
            "خيال" to "12",
            "إثارة" to "38",
            "دراما" to "4",
            "فنون قتالية" to "37",
            "فانتازي" to "141",
            "رومانسي" to "5",
            "قوى خارقة" to "33",
            "سحر" to "18",
            "كوميدي" to "19",
            "شونين" to "34",
            "وحوش" to "30",
            "خارق للطبيعة" to "86",
            "ويب-تون" to "43",
            "نظام" to "1098",
            "إعادة إحياء" to "17",
            "غموض" to "23",
            "شوجو" to "16",
            "تاريخي" to "83",
            "تناسخ" to "1014",
            "موريم" to "1025",
            "شياطين" to "203",
            "دموي" to "369",
            "زمكاني" to "52",
            "ايسكاي" to "65",
            "الحياة المدرسية" to "11",
            "فوق الطبيعة" to "101",
            "حريم" to "63",
            "كوميديا" to "1449",
            "لعبة" to "199",
            "سينين" to "41",
            "الحياة اليومية" to "44",
            "رعب" to "20",
            "نفسي" to "59",
            "خيال علمي" to "13",
            "جوسيه" to "104",
            "شريحة من الحياة" to "21",
            "العاب فيديو" to "415",
            "انتقام" to "1455",
            "تراجيدي" to "283",
            "حديث" to "1015",
            "ايتشي" to "90",
            "زراعة" to "1163",
            "زومبي" to "418",
            "مصاصى الدماء" to "129",
            "مأساوي" to "1164",
            "حربي" to "377",
            "بالغ" to "165",
            "طبي" to "75",
            "نجاة" to "1454",
            "جريمة" to "789",
            "جنون" to "1451",
            "راشد" to "745",
            "مافيا" to "413",
            "آلات" to "292",
            "رياضة" to "394",
            "شريحة حياة" to "1453",
            "طبخ" to "450",
            "عسكري" to "1149",
            "مستحضر ارواح" to "1450",
        )
    }
}
