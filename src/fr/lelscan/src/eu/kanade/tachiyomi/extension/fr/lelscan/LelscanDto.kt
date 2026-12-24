package eu.kanade.tachiyomi.extension.fr.lelscan

import kotlinx.serialization.Serializable

@Serializable
class ReaderDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val src: String,
)
