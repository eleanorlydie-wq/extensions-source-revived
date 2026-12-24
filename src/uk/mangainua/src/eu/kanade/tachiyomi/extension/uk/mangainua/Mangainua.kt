package eu.kanade.tachiyomi.extension.uk.mangainua

import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import kotlin.getValue

class Mangainua :
    HttpSource(),
    ConfigurableSource {
    // Info
    override val name = "MANGA/in/UA"
    override val baseUrl = "https://manga.in.ua"
    override val lang = "uk"
    override val supportsLatest = true

    private val preferences by getPreferencesLazy()

    override fun headersBuilder() = super.headersBuilder()
        .add("Origin", "$baseUrl/")
        .add("Referer", "$baseUrl/")

    override val client = network.client.newBuilder()
        .rateLimit(2) { it.encodedPath.contains("/ajax/") }
        .rateLimit(5)
        .build()

    // ============================== Popular ===============================
    override fun popularMangaRequest(page: Int) = makeSearchRequest("pop", page)

    override fun popularMangaParse(response: Response) = mangaParse(response)

    // ============================== Latest ======================================
    override fun latestUpdatesRequest(page: Int) = makeSearchRequest("new", page)

    override fun latestUpdatesParse(response: Response) = mangaParse(response)

    // ============================== Search ======================================
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList) = makeSearchRequest("pop", page, query, filters)

    override fun searchMangaParse(response: Response) = mangaParse(response)

    private fun makeSearchRequest(sortBy: String, page: Int, query: String = "", filters: FilterList? = null): Request {
        val url = "$baseUrl/engine/ajax/mgsearch.php".toHttpUrl().newBuilder().apply {
            addQueryParameter("mode", "catalog")
            var sort = sortBy

            if (query.isNotEmpty()) {
                // Search by title
                addQueryParameter("q", query)
                if (hideChaptersByTag) addIgnoredTags()
            } else if (filters.isNullOrEmpty()) {
                addIgnoredTags()
            } else {
                // Search by filters
                filters.forEach { filter ->
                    when (filter) {
                        is TagFilter -> {
                            filter.included?.let { addQueryParameter("g", it.joinToString(",")) }
                            filter.excluded?.let { addQueryParameter("xg", it.joinToString(",")) }
                        }
                        is StatusFilter -> filter.selected?.let { addQueryParameter("st", it) }
                        is CategoriesFilter -> filter.selected?.let { addQueryParameter("type", it) }
                        is AgeFilter -> filter.selected?.let { addQueryParameter("age", it) }
                        is SizeFilter -> filter.selected?.let { addRange("c1", "c2", it) }
                        is YearsFilter -> filter.selected?.let { addRange("y1", "y2", it) }
                        is SortFilter -> filter.selected?.let { sort = it }
                        else -> {}
                    }
                }
            }

            addQueryParameter("sort", sort)
            addQueryParameter("page", page.toString())
            addQueryParameter("per", "36")
        }.build()

        return GET(url, ajaxHeaders())
    }

    private fun HttpUrl.Builder.addIgnoredTags() {
        val ignoredTagsSettings = ignoreTags()
        if (ignoredTagsSettings.isNotEmpty()) addQueryParameter("xg", ignoredTagsSettings.joinToString(","))
    }

    private fun HttpUrl.Builder.addRange(from: String, to: String, range: String) {
        addQueryParameter(from, range.substringBefore(","))
        addQueryParameter(to, range.substringAfter(","))
    }

    private fun mangaParse(response: Response): MangasPage {
        val data = response.parseAs<SearchDto>()
        return MangasPage(data.items.mapNotNull { it.toSManga(baseUrl) }, data.page < data.pages)
    }

    // ============================== Manga Details ======================================

    override fun mangaDetailsParse(response: Response) = SManga.create().apply {
        val document = response.asJsoup()
        title = document.selectFirst(".mt-title")!!.ownText()
        description = document.selectFirst(".mt-desc")?.wholeText()?.trim()
        thumbnail_url = document.selectFirst(".mt-cover img")?.absUrl("src")
        status = when (document.selectFirst(".mt-status a")?.text()) {
            "Триває" -> SManga.ONGOING
            "Заморожено" -> SManga.ON_HIATUS
            "Покинуто" -> SManga.CANCELLED
            "Закінчений" -> SManga.COMPLETED
            else -> SManga.UNKNOWN
        }
        genre = buildList {
            document.selectFirst(".mt-tag--type")?.text()?.let(::add)
            addAll(document.select(".mt-genres a").eachText())
        }.joinToString()
    }

    // ============================== Chapters ======================================

    override fun chapterListRequest(manga: SManga): Request {
        // /mangas/<category>/<id>-<name>.html
        val newsId = manga.url.substringAfterLast("/").substringBefore("-")
        val body = FormBody.Builder()
            .add("news_id", newsId)
            .build()

        return POST("$baseUrl/engine/ajax/controller.php?mod=mgchapters", ajaxHeaders(), body)
    }

    override fun chapterListParse(response: Response): List<SChapter> = response.parseAs<ChaptersDto>().chapters
        .map { it.toSChapter(baseUrl) }
        .asReversed()

    // ============================== Images ======================================

    override fun pageListParse(response: Response): List<Page> = response.asJsoup()
        .select(".rd-pages img")
        .mapIndexed { index, element -> Page(index, imageUrl = element.absUrl("src")) }

    override fun imageUrlParse(response: Response): String = throw UnsupportedOperationException()

    // ============================== Utilities ======================================

    private fun ajaxHeaders() = headersBuilder()
        .add("X-Requested-With", "XMLHttpRequest")
        .build()

    override fun getFilterList() = FilterList(
        Filter.Header("Фільтри не застосовуються під час пошуку за назвою"),
        CategoriesFilter(),
        StatusFilter(),
        TagFilter(ignoreTags()),
        SortFilter("pop"),
        SizeFilter(),
        AgeFilter(),
        YearsFilter(),
        Filter.Separator(),
    )

    private fun ignoreTags(): Set<String> = preferences.getStringSet(SITE_TAGS_PREF, emptySet<String>())!!
    private val hideChaptersByTag = preferences.getBoolean(SITE_TAGS_SEARCH, false)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        MultiSelectListPreference(screen.context).apply {
            key = SITE_TAGS_PREF
            title = SITE_TAGS_PREF_TITLE
            val tags = TagFilter.options
            entries = tags.map { it.first }.toTypedArray()
            entryValues = tags.map { it.second }.toTypedArray()
            summary = tags.filter { it.second in ignoreTags() }
                .joinToString { it.first }
                .ifEmpty { "Не вибрано" } + SITE_TAGS_PREF_SUM
            dialogTitle = "Виберіть категорії які потрібно сховати"
            setDefaultValue(emptySet<String>())

            setOnPreferenceChangeListener { _, values ->
                @Suppress("UNCHECKED_CAST")
                val selected = values as Set<String>
                this.summary = tags.filter { it.second in selected }
                    .joinToString { it.first }
                    .ifEmpty { "Не вибрано" } + SITE_TAGS_PREF_SUM
                true
            }
        }.let(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = SITE_TAGS_SEARCH
            title = SITE_TAGS_SEARCH_TITLE
            summary = SITE_TAGS_SEARCH_SUM
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    companion object {
        private const val SITE_TAGS_PREF = "site_hidden_tags"
        private const val SITE_TAGS_PREF_TITLE = "Приховані категорії"
        private const val SITE_TAGS_PREF_SUM = "\nⓘЦі категорії завжди будуть приховані в 'Популярне', 'Новинки' та 'Фільтр'."
        private const val SITE_TAGS_SEARCH = "site_hidden_tags_search"
        private const val SITE_TAGS_SEARCH_TITLE = "Приховувати обрані категорії при пошуку за назвою"
        private const val SITE_TAGS_SEARCH_SUM = "\nⓘ При зміні цього параметра необхідно перезапустити програму з повною зупинкою."
    }
}
