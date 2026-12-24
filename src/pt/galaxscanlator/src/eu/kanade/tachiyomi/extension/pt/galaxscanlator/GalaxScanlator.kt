package eu.kanade.tachiyomi.extension.pt.galaxscanlator

import eu.kanade.tachiyomi.multisrc.zeistmanga.Genre
import eu.kanade.tachiyomi.multisrc.zeistmanga.ZeistManga
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.util.asJsoup
import keiyoushi.network.rateLimit
import okhttp3.Response
import org.jsoup.Jsoup
import kotlin.time.Duration.Companion.seconds

class GalaxScanlator :
    ZeistManga(
        "GALAX Scans",
        "https://galaxscanlator.blogspot.com",
        "pt-BR",
    ) {
    override val client = super.client.newBuilder()
        .rateLimit(5, 2.seconds)
        .build()

    override val popularMangaSelector = "#PopularPosts2 article"
    override val popularMangaSelectorTitle = "h4"
    override val popularMangaSelectorUrl = "a"

    // The cover grid and the post body holding #synopsis and #extra-info are siblings inside #Blog1
    override val mangaDetailsSelector = "#Blog1"
    override val mangaDetailsSelectorGenres = "dt:contains(Gênero) + dd a[rel=tag]"
    override val mangaDetailsSelectorInfo = "#append-info > div, #extra-info > dl"
    override val mangaDetailsSelectorInfoTitle = "dt"
    override val mangaDetailsSelectorInfoDescription = "dd"

    override val useNewChapterFeed = true
    override val chapterCategory = "Chapter"
    override val pageListSelector = "#reader"

    // Newer ZeistManga "Zero Preload" reader stores the chapter's raw HTML
    // (unencrypted for non-locked chapters) inside a hidden textarea instead
    // of rendering <img> tags directly, so the images must be re-parsed
    // out of that raw text instead of queried straight from the document.
    // Locked chapters and novels have no images there, so say why instead of
    // returning an empty page list.
    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        val rawData = document.selectFirst("#zeist-raw-data")?.text()

        if (!rawData.isNullOrBlank()) {
            if (rawData.contains("<img")) {
                val fragment = Jsoup.parseBodyFragment(rawData, document.location())
                return fragment.select("img[src]").mapIndexed { i, img ->
                    Page(i, "", img.attr("abs:src"))
                }
            }

            throw Exception(
                when {
                    rawData.contains("drive.google.com") -> "Capítulo de novel no Google Drive: abra no WebView"
                    LOCKED_REGEX.matches(rawData) -> "Capítulo protegido por senha: abra no WebView e digite a senha do site"
                    else -> "Capítulo de novel: abra no WebView"
                },
            )
        }

        return document.select(pageListSelector).select("img[src]").mapIndexed { i, img ->
            Page(i, "", img.attr("abs:src"))
        }
    }

    override val hasFilters = true
    override val hasLanguageFilter = false

    override fun getGenreList(): List<Genre> = listOf(
        Genre("Ação", "Ação"),
        Genre("Artes Marciais", "Artes Marciais"),
        Genre("Aventura", "Aventura"),
        Genre("Comédia", "Comédia"),
        Genre("Drama", "Drama"),
        Genre("Ecchi", "Ecchi"),
        Genre("Escolar", "Escolar"),
        Genre("Esportes", "Esportes"),
        Genre("Fantasia", "Fantasia"),
        Genre("Harém", "Harém"),
        Genre("Horror", "Horror"),
        Genre("Isekai", "Isekai"),
        Genre("Josei", "Josei"),
        Genre("Magia", "Magia"),
        Genre("Militar", "Militar"),
        Genre("Mistério", "Mistério"),
        Genre("Monstros", "Monstros"),
        Genre("Psicológico", "Psicológico"),
        Genre("Romance", "Romance"),
        Genre("Sci-fi", "Sci-fi"),
        Genre("Seinen", "Seinen"),
        Genre("Shoujo", "Shoujo"),
        Genre("Shounen", "Shounen"),
        Genre("Sobrenatural", "Sobrenatural"),
        Genre("Tragédia", "Tragédia"),
        Genre("Vampiros", "Vampiros"),
        Genre("Vida Cotidiana", "Vida Cotidiana"),
        Genre("Vida Escolar", "Vida Escolar"),
        Genre("Yuri", "Yuri"),
    )

    companion object {
        private val LOCKED_REGEX = Regex("""[A-Za-z0-9+/\s]+={0,2}\s*""")
    }
}
