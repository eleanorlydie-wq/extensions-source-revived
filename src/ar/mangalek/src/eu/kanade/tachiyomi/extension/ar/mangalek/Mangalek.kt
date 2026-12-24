package eu.kanade.tachiyomi.extension.ar.mangalek

import android.content.SharedPreferences
import android.widget.Toast
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.SChapter
import keiyoushi.utils.getPreferencesLazy
import okhttp3.Request
import org.jsoup.nodes.Element
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

private const val BASE_URL_PREF_KEY = "customBaseUrl"
private const val DEFAULT_BASE_URL_PREF = "defaultBaseUrl"
private const val BASE_URL_PREF_TITLE = "رابط مخصص لمانجا ليك"
private const val SUMMARY_MIRROR = "يُستخدم عنوان الوصول حاليًا. أدخل رابطًا مخصصًا لتجاوزه"
private const val SUMMARY_CUSTOM = "الرابط المخصص نشط. قم بإفراغ هذا الحقل للعودة لاستخدام عنوان الوصول"

private const val MIRROR_PREF_KEY = "MIRROR"
private const val MIRROR_PREF_TITLE = "عنوان الوصول لمانجا ليك"
internal val MIRROR_PREF_ENTRY_VALUES = arrayOf(
    "https://mangaleknet.com",
    "https://lekmanga.online",
    "https://like-manga.net",
    "https://lekmanga.site",
    "https://manga-leko.site",
)
private val MIRROR_PREF_DEFAULT_VALUE = MIRROR_PREF_ENTRY_VALUES[0]
private const val OLD_BASE_URL = "https://mangalik.net"
private const val RESTART_TACHIYOMI = ".لتطبيق الإعدادات الجديدة أعد تشغيل التطبيق"

class Mangalek :
    Madara(
        "مانجا ليك",
        MIRROR_PREF_DEFAULT_VALUE,
        "ar",
        SimpleDateFormat("MMMM dd, yyyy", Locale("ar")),
    ),
    ConfigurableSource {

    override val fetchGenres = false
    override val useLoadMoreRequest = LoadMoreStrategy.Always
    override val chapterUrlSuffix = ""

    // Some entries have no chapter type on this site and would be hidden
    override val filterNonMangaItems = false

    override val baseUrl by lazy {
        when {
            System.getenv("CI") == "true" -> MIRROR_PREF_ENTRY_VALUES.joinToString("#, ")
            !preferences.getString(BASE_URL_PREF_KEY, "").isNullOrBlank() -> preferences.getString(BASE_URL_PREF_KEY, "")!!
            else -> preferences.getString(MIRROR_PREF_KEY, MIRROR_PREF_DEFAULT_VALUE)!!
        }
    }

    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val mirrorPref = ListPreference(screen.context).apply {
            key = MIRROR_PREF_KEY
            title = MIRROR_PREF_TITLE
            entries = MIRROR_PREF_ENTRY_VALUES
            entryValues = MIRROR_PREF_ENTRY_VALUES
            setDefaultValue(MIRROR_PREF_DEFAULT_VALUE)
            summary = "%s"

            setOnPreferenceChangeListener { _, _ ->
                Toast.makeText(screen.context, RESTART_TACHIYOMI, Toast.LENGTH_LONG).show()
                true
            }
        }

        val baseUrlPref = androidx.preference.EditTextPreference(screen.context).apply {
            key = BASE_URL_PREF_KEY
            title = BASE_URL_PREF_TITLE
            dialogTitle = BASE_URL_PREF_TITLE
            setDefaultValue("")
            summary = when (preferences.getString(BASE_URL_PREF_KEY, "").isNullOrBlank()) {
                true -> SUMMARY_MIRROR
                false -> SUMMARY_CUSTOM
            }

            setOnPreferenceChangeListener { pref, value ->
                pref.summary = when (value.toString().isNotBlank()) {
                    true -> SUMMARY_CUSTOM
                    false -> SUMMARY_MIRROR
                }

                Toast.makeText(screen.context, RESTART_TACHIYOMI, Toast.LENGTH_LONG).show()
                true
            }
        }

        screen.addPreference(mirrorPref)
        screen.addPreference(baseUrlPref)
    }

    init {
        preferences.getString(DEFAULT_BASE_URL_PREF, null).let { prefDefaultBaseUrl ->
            if (prefDefaultBaseUrl != MIRROR_PREF_DEFAULT_VALUE) {
                preferences.edit()
                    // clear custom base URL
                    .putString(BASE_URL_PREF_KEY, "")
                    // reset mirror to first entry
                    .putString(MIRROR_PREF_KEY, MIRROR_PREF_DEFAULT_VALUE)
                    // store new default mirror
                    .putString(DEFAULT_BASE_URL_PREF, MIRROR_PREF_DEFAULT_VALUE)
                    .apply()
            }
        }
    }

    private val formatOne = SimpleDateFormat("MMMM dd, yyyy", Locale("ar"))
    private val formatTwo = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    override fun parseChapterDate(date: String?): Long {
        date ?: return 0L

        return try {
            formatOne.parse(date)!!.time
        } catch (_: ParseException) {
            try {
                formatTwo.parse(date)!!.time
            } catch (_: ParseException) {
                0L
            }
        }
    }

    // Chapters are stored with the full address, keep the old domain in it so read marks survive the move
    override fun chapterFromElement(element: Element): SChapter = super.chapterFromElement(element).apply {
        url = url.replaceFirst(MIRROR_PREF_DEFAULT_VALUE, OLD_BASE_URL)
    }

    override fun pageListRequest(chapter: SChapter): Request = if (chapter.url.startsWith(OLD_BASE_URL)) {
        GET(chapter.url.replaceFirst(OLD_BASE_URL, MIRROR_PREF_DEFAULT_VALUE), headers)
    } else {
        super.pageListRequest(chapter)
    }
}
