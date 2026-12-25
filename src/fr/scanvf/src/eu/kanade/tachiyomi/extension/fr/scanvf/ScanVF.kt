package eu.kanade.tachiyomi.extension.fr.scanvf

import eu.kanade.tachiyomi.multisrc.mmrcms.MMRCMS
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Request
import kotlin.math.min

class ScanVF :
    MMRCMS(
        "Scan VF",
        "https://www.scan-vf.net",
        "fr",
        supportsAdvancedSearch = false,
    ) {
    // The site answers a list without a sort order with an error 404.
    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val request = super.searchMangaRequest(page, query, filters)
        if (query.isNotEmpty() || request.url.queryParameter("sortBy") != null) {
            return request
        }

        return request.newBuilder()
            .url(
                request.url.newBuilder()
                    .addQueryParameter("sortBy", "name")
                    .addQueryParameter("asc", "true")
                    .build(),
            )
            .build()
    }

    override fun parseSearchDirectory(page: Int): MangasPage {
        val manga = searchDirectory.subList((page - 1) * 24, min(page * 24, searchDirectory.size))
            .map {
                SManga.create().apply {
                    url = "/${it.data}"
                    title = it.value
                    thumbnail_url = guessCover(url, null)
                }
            }
        val hasNextPage = page * 24 < searchDirectory.size

        return MangasPage(manga, hasNextPage)
    }
}
