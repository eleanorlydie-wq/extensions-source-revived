package eu.kanade.tachiyomi.extension.es.kazokuden

import eu.kanade.tachiyomi.multisrc.madara.Madara
import java.text.SimpleDateFormat
import java.util.Locale

class KazokuDen :
    Madara(
        "Kazoku Den",
        "https://www.kazokuden.com",
        "es",
        dateFormat = SimpleDateFormat("MMMM dd, yyyy", Locale("es")),
    ) {
    override val useNewChapterEndpoint = true

    // The search page uses the same cards as the list of titles.
    override fun searchMangaSelector() = popularMangaSelector()
}
