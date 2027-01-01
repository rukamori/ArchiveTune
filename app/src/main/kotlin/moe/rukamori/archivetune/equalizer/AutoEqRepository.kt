/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.AutoEqEnabledKey
import moe.rukamori.archivetune.constants.AutoEqProfileJsonKey
import moe.rukamori.archivetune.constants.AutoEqToneKey
import moe.rukamori.archivetune.playback.EqualizerJson
import moe.rukamori.archivetune.utils.dataStore
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutoEqRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val remoteDataSource: AutoEqRemoteDataSource,
    ) {
        private val catalogMutex = Mutex()
        private var catalog: List<AutoEqEntry>? = null

        val settings: Flow<AutoEqSettings> =
            context.dataStore.data
                .map { Triple(it[AutoEqEnabledKey] ?: false, it[AutoEqProfileJsonKey], it[AutoEqToneKey]) }
                .distinctUntilChanged()
                .map { (enabled, profile, tone) -> decodeAutoEqSettings(enabled, profile, tone) }
                .flowOn(Dispatchers.IO)

        suspend fun loadCatalog(): List<AutoEqEntry> =
            withContext(Dispatchers.IO) {
                catalogMutex.withLock {
                    catalog ?: readCatalog().also { catalog = it }
                }
            }

        suspend fun selectProfile(entry: AutoEqEntry) =
            withContext(Dispatchers.IO) {
                val profile = parseProfile(entry, remoteDataSource.fetchParametricEq(entry.path))
                context.dataStore.edit { preferences ->
                    preferences[AutoEqProfileJsonKey] = EqualizerJson.json.encodeToString(profile)
                    preferences[AutoEqEnabledKey] = true
                }
                Unit
            }

        suspend fun setEnabled(enabled: Boolean) {
            withContext(Dispatchers.IO) { context.dataStore.edit { it[AutoEqEnabledKey] = enabled } }
        }

        suspend fun setTone(tone: AutoEqTone) {
            withContext(Dispatchers.IO) { context.dataStore.edit { it[AutoEqToneKey] = tone.storageValue } }
        }

        suspend fun clearProfile() {
            withContext(Dispatchers.IO) {
                context.dataStore.edit { preferences ->
                    preferences.remove(AutoEqProfileJsonKey)
                    preferences[AutoEqEnabledKey] = false
                }
            }
        }

        private suspend fun readCatalog(): List<AutoEqEntry> {
            val cache = File(context.filesDir, CATALOG_CACHE_PATH)
            if (cache.isFile && System.currentTimeMillis() - cache.lastModified() < CATALOG_TTL_MS) {
                val cached = parseCatalog(cache.readText())
                if (cached.isNotEmpty()) return cached
            }
            return try {
                val raw = remoteDataSource.fetchIndex()
                val entries = parseCatalog(raw)
                if (entries.isEmpty()) throw IOException("AutoEq index has no profiles")
                writeCache(cache, raw)
                entries
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                cache.takeIf(File::isFile)?.let { parseCatalog(it.readText()) }?.takeIf { it.isNotEmpty() } ?: throw exception
            }
        }

        private fun writeCache(
            cache: File,
            raw: String,
        ) {
            val directory = cache.parentFile ?: return
            if (!directory.isDirectory && !directory.mkdirs()) return
            val pending = File(directory, "${cache.name}.tmp")
            try {
                pending.writeText(raw)
                if (!pending.renameTo(cache)) pending.delete()
            } catch (exception: IOException) {
                Log.w(LOG_TAG, "Unable to cache the AutoEq index", exception)
                pending.delete()
            }
        }

        private fun parseCatalog(raw: String): List<AutoEqEntry> =
            raw
                .lineSequence()
                .mapNotNull(::parseEntry)
                .distinctBy(AutoEqEntry::path)
                .toList()
                .sortedWith(compareBy({ it.brand.lowercase() }, { it.model.lowercase() }, { it.source.lowercase() }))

        private fun parseEntry(line: String): AutoEqEntry? {
            val match = INDEX_LINE.find(line.trimEnd()) ?: return null
            val (name, path) = match.destructured
            val segments = path.split('/')
            if (segments.size != 3 || path.any { it == '?' || it == '#' || it == '\\' }) return null
            val decoded = segments.map { Uri.decode(it) }
            if (decoded.any { it == "." || it == ".." || it.isBlank() }) return null
            val (source, formFolder) = decoded
            val form =
                when {
                    formFolder.endsWith("over-ear") -> AutoEqForm.OVER_EAR
                    formFolder.endsWith("in-ear") -> AutoEqForm.IN_EAR
                    formFolder.endsWith("earbud") -> AutoEqForm.EARBUD
                    else -> return null
                }
            val words = name.split(' ')
            val brandWords = if (words.size > 3 && words[1] == "&") 3 else 1
            val brand = words.take(brandWords).joinToString(" ")
            val model = words.drop(brandWords).joinToString(" ").ifBlank { name }
            return AutoEqEntry(path = path, name = name, brand = brand, model = model, source = source, form = form)
        }

        private fun parseProfile(
            entry: AutoEqEntry,
            raw: String,
        ): AutoEqProfile {
            var preampDb: Float? = null
            val filters = mutableListOf<ParametricFilter>()
            raw.lineSequence().forEach { line ->
                PREAMP_LINE.find(line)?.let { preampDb = it.groupValues[1].toFloat().coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB) }
                FILTER_LINE.find(line)?.let { match ->
                    val (type, frequency, gain, q) = match.destructured
                    filters +=
                        ParametricFilter(
                            type =
                                when (type) {
                                    "PK" -> ParametricFilterType.PEAKING
                                    "LS", "LSC" -> ParametricFilterType.LOW_SHELF
                                    else -> ParametricFilterType.HIGH_SHELF
                                },
                            frequencyHz = frequency.toFloat().coerceIn(MIN_FILTER_HZ, MAX_FILTER_HZ),
                            gainDb = gain.toFloat().coerceIn(-MAX_GAIN_DB, MAX_GAIN_DB),
                            q = (q.toFloatOrNull() ?: DEFAULT_SHELF_Q).coerceIn(MIN_Q, MAX_Q),
                        )
                }
            }
            val preamp = preampDb
            if (preamp == null || filters.isEmpty() || filters.size > MAX_FILTERS) {
                throw IOException("Invalid AutoEq parametric profile")
            }
            return AutoEqProfile(
                path = entry.path,
                brand = entry.brand,
                model = entry.model,
                source = entry.source,
                form = entry.form,
                preampDb = preamp,
                filters = filters,
            )
        }

        private companion object {
            const val LOG_TAG = "AutoEqRepository"
            const val CATALOG_CACHE_PATH = "autoeq/index.md"
            const val CATALOG_TTL_MS = 7L * 24 * 60 * 60 * 1000
            const val MAX_FILTERS = 32
            const val MAX_GAIN_DB = 30f
            const val MIN_FILTER_HZ = 10f
            const val MAX_FILTER_HZ = 22_000f
            const val MIN_Q = 0.05f
            const val MAX_Q = 20f
            const val DEFAULT_SHELF_Q = 0.7f
            val INDEX_LINE = Regex("""^- \[(.+?)\]\(\./(.+)\) by .+$""")
            val PREAMP_LINE = Regex("""^Preamp:\s*(-?\d+(?:\.\d+)?)\s*dB""")
            val FILTER_LINE =
                Regex("""^Filter\s+\d+:\s+ON\s+(PK|LSC|HSC|LS|HS)\s+Fc\s+(\d+(?:\.\d+)?)\s+Hz\s+Gain\s+(-?\d+(?:\.\d+)?)\s+dB(?:\s+Q\s+(\d+(?:\.\d+)?))?""")
        }
    }
