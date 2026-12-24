package eu.kanade.tachiyomi.extension.en.spyfakku

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
class HentaiLib(
    val archives: List<Hentai>,
    val page: Int,
    val limit: Int,
    val total: Int,
)

@Serializable
class Hentai(
    val id: Int,
    val hash: String,
    val title: String,
    val thumbnail: Int,
    val pages: Int,
    val tags: List<Name>?,
) {
    val isBlocked get() = isBlocked(title, tags)
}

@Serializable
class ShortHentai(
    val title: String? = null,
    val hash: String,
    val thumbnail: Int,
    val description: String?,
    val released_at: String? = null,
    val created_at: String? = null,
    var releasedAt: String? = null,
    var createdAt: String? = null,
    val tags: List<Name>?,
    val size: Long,
    val pages: Int,
) {
    init {
        releasedAt = released_at ?: releasedAt
        createdAt = created_at ?: createdAt
    }

    val isBlocked get() = isBlocked(title, tags)
}

@Serializable
class Name(
    val namespace: String,
    val name: String,
)

// Hard-coded and not configurable. Covers titles and tags only, so untagged works can get through.
private val BLOCKED_CONTENT = Regex("""\b(loli(s|ta|tas|con|cons)?|shota(s|con|cons)?|toddler[ -]?con|kodomo|pre[ -]?teens?|under[ -]?aged?|shoujo[ -]?kyouiku|comic lo)\b""", RegexOption.IGNORE_CASE)

private fun isBlocked(title: String?, tags: List<Name>?) = (tags.orEmpty().map { it.name } + title.orEmpty()).any { BLOCKED_CONTENT.containsMatchIn(it.replace('_', ' ')) }

@Serializable
class Nodes(
    val nodes: List<Data>,
)

@Serializable
class Data(
    val data: List<JsonElement>,
)

@Serializable
class HentaiIndexes(
    val title: Int? = null,
    val hash: Int,
    val thumbnail: Int,
    val description: Int,
    val releasedAt: Int,
    val createdAt: Int,
    val tags: Int,
    val size: Int,
    val pages: Int,
)
