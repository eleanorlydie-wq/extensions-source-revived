package eu.kanade.tachiyomi.extension.pt.vegitoons

import eu.kanade.tachiyomi.multisrc.greenshit.GreenShit
import eu.kanade.tachiyomi.source.model.SManga

class Vegitoons : GreenShit() {
    override val apiUrl = "https://api.vegitoons.black"
    override val cdnUrl = "https://cdn.vegitoons.black"
    override val cdnApiUrl = "https://api.vegitoons.black/cdn"
    override val baseUrl = "https://vegitoons.black"
    override val lang = "pt-BR"
    override val name = "Vegitoons"
    override val scanId = "1"

    // The site cannot sort by rating
    override fun getSortFilterOptions() = super.getSortFilterOptions()
        .filterNot { it.second == "rating" }
        .toTypedArray()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl${manga.url}"
}
