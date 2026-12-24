package eu.kanade.tachiyomi.extension.en.kaynscans

import eu.kanade.tachiyomi.multisrc.vinetheme.VineTheme
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Request

class KaynScans :
    VineTheme(
        "Kayn Scans",
        "en",
        "https://kaynscans.com",
    ) {

    // Entries saved while the site ran on Keyoapp hold a path instead of a slug
    override fun chapterListRequest(manga: SManga): Request {
        if (manga.url.startsWith('/')) {
            throw Exception("Migrate entry from '$name' to '$name'")
        }
        return super.chapterListRequest(manga)
    }

    override fun pageListRequest(chapter: SChapter): Request {
        if (!chapter.url.startsWith("/series/")) {
            throw Exception("Migrate entry from '$name' to '$name'")
        }
        return super.pageListRequest(chapter)
    }
}
