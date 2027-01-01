/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.EpisodeItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.innertube.models.PodcastItem
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.innertube.models.YTItem
import java.text.Normalizer
import java.util.Locale

internal class SearchRelevance(
    query: String,
) {
    private val queryTokens = tokenize(normalize(query))

    fun isExactMatch(item: YTItem): Boolean = tier(item) == EXACT_MATCH

    fun <T : YTItem> rank(items: List<T>): List<T> = items.sortedBy { tier(it) }

    private fun tier(item: YTItem): Int {
        if (queryTokens.isEmpty()) return UNMATCHED
        val title = normalize(item.title)
        val creatorTokens = item.creatorNames().flatMapTo(mutableSetOf()) { tokenize(normalize(it)) }
        if (!(tokenize(title) + creatorTokens).containsAll(queryTokens)) return UNMATCHED
        val coreTitleTokens = tokenize(title.replace(BracketedText, " "))
        val songTitleTokens = (coreTitleTokens - creatorTokens).ifEmpty { coreTitleTokens }
        return if (songTitleTokens.isNotEmpty() && queryTokens.containsAll(songTitleTokens)) {
            EXACT_MATCH
        } else {
            ALL_WORDS_MATCH
        }
    }

    private fun YTItem.creatorNames(): List<String> =
        when (this) {
            is SongItem -> artists.map { it.name }
            is AlbumItem -> artists.orEmpty().map { it.name }
            is PlaylistItem -> listOfNotNull(author?.name)
            is PodcastItem -> listOfNotNull(author?.name)
            is EpisodeItem -> listOfNotNull(podcast?.name)
            is ArtistItem -> emptyList()
        }

    private fun normalize(text: String): String =
        Normalizer
            .normalize(text, Normalizer.Form.NFKD)
            .replace(LatinDiacritics, "")
            .replace(Apostrophes, "")
            .lowercase(Locale.ROOT)

    private fun tokenize(text: String): Set<String> = text.split(TokenSeparators).filterTo(mutableSetOf()) { it.isNotEmpty() }

    private companion object {
        const val EXACT_MATCH = 0
        const val ALL_WORDS_MATCH = 1
        const val UNMATCHED = 2

        val LatinDiacritics = Regex("[\\u0300-\\u036F]+")
        val Apostrophes = Regex("['’]")
        val BracketedText = Regex("""\([^)]*\)|\[[^\]]*\]|【[^】]*】""")
        val TokenSeparators = Regex("""[^\p{L}\p{M}\p{N}]+""")
    }
}
