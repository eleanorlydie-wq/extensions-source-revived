package eu.kanade.tachiyomi.extension.es.hadesnofansub

import eu.kanade.tachiyomi.multisrc.madara.Madara
import eu.kanade.tachiyomi.network.asObservable
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import rx.Observable
import java.text.SimpleDateFormat
import java.util.Locale

class HadesNoFansub :
    Madara(
        "Hades no Fansub",
        "https://lectorhades.latamtoon.com",
        "es",
        dateFormat = SimpleDateFormat("MM/dd/yyyy", Locale("es")),
    ) {
    override val useNewChapterEndpoint = true

    // The title page has no chapters, so they are requested directly. The site redirects the page of a title
    // whose address has changed, but not this request: then the page is loaded first.
    override fun fetchChapterList(manga: SManga): Observable<List<SChapter>> {
        // Titles saved before the change of the domain have the old path
        val mangaUrl = manga.url.replaceFirst("/manga/", "/$mangaSubString/").removeSuffix("/")

        return client.newCall(xhrChaptersRequest(baseUrl + mangaUrl)).asObservable().flatMap { response ->
            val chapters = if (response.isSuccessful) chapterListParse(response) else emptyList()
            response.close()
            if (chapters.isNotEmpty()) Observable.just(chapters) else super.fetchChapterList(manga)
        }
    }

    override val mangaSubString = "tmo"

    override val useLoadMoreRequest = LoadMoreStrategy.Never

    override val mangaDetailsSelectorStatus = "div.summary_content > div.post-content div.post-content_item:has(div.summary-heading:contains(Status)) div.summary-content"

    override val mangaDetailsSelectorTag = "div.tags-content a.notUsed" // Site uses this for the scanlator
}
