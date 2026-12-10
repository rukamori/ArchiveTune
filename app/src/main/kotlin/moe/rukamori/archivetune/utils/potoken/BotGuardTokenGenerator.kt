/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils.potoken

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.MainThread
import androidx.collection.ArrayMap
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.morideobfuscator.youtubei.YoutubeiNetworkConfiguration
import moe.rukamori.archivetune.playback.stream.PlaybackHttpClient
import moe.rukamori.archivetune.playback.stream.playbackNetworkConfiguration
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Generates cryptographically valid PoTokens by running YouTube's BotGuard
 * challenge inside a headless [WebView].
 *
 * ## Lifecycle
 *
 * 1. [initialize] — called once from `Application.onCreate()` with the app context.
 * 2. [preWarm] — optional, boots the WebView at startup to avoid first-call delay.
 * 3. [mintToken] — suspend function, called per video. Reuses the engine until
 *    it expires (~50 min) or the session changes.
 * 4. [onAppBackgrounded] — releases the WebView to free ~50 MB of memory.
 *
 * ## Optimizations
 *
 * - **Suspend API** — [mintToken] is a suspend function, never blocks the calling thread.
 * - **Pre-warm** — [preWarm] bootstraps the engine at app startup so the first
 *   real mint is instant.
 * - **Player token cache** — Caches per-video tokens (LRU, max 200) to avoid
 *   redundant mints when the same video is played multiple times.
 * - **Session token reuse** — The session token is minted once per engine and
 *   reused for all videos until the engine expires or the session changes.
 * - **Trusted engine selection** — YouTube grades every BotGuard answer when it issues the
 *   integrity token and that verdict never changes for the engine. New engines are therefore
 *   created until one is graded trusted (see [TRUSTED_INTEGRITY_TOKEN_MAX_BYTES]) instead of
 *   discovering a rejected engine through googlevideo 403 responses.
 * - **Background cleanup** — [onAppBackgrounded] releases the WebView to free memory.
 *   The engine is recreated on the next [mintToken] call.
 */
object BotGuardTokenGenerator {
    private const val TAG = "BotGuardTokenGen"
    private const val CHALLENGE_PAGE_URL = "https://www.youtube.com/?hl=en"
    private const val GENERATE_IT_URL = "https://www.youtube.com/api/jnn/v1/GenerateIT"
    private const val REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
    private const val FALLBACK_CHROME_MAJOR_VERSION = 131
    private const val JS_BRIDGE = "BotGuardBridge"

    /** Timeout for first call (cold start: WebView boot + BotGuard bootstrap). */
    private const val COLD_START_TIMEOUT_MS = 45_000L

    /** Timeout for subsequent calls (warm: just mint a token). */
    private const val WARM_TIMEOUT_MS = 5_000L

    private const val MAX_TRUSTED_ENGINE_ATTEMPTS = 6
    private const val TRUSTED_ENGINE_SEARCH_BUDGET_MS = 30_000L
    private const val UNTRUSTED_SEARCH_COOLDOWN_MS = 120_000L

    /** Maximum number of cached player tokens. */
    private const val PLAYER_TOKEN_CACHE_SIZE = 200

    private val clientUserAgent: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val chromeMajorVersion =
            WebView
                .getCurrentWebViewPackage()
                ?.versionName
                ?.substringBefore('.')
                ?.toIntOrNull()
                ?: FALLBACK_CHROME_MAJOR_VERSION
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/${chromeMajorVersion}.0.0.0 Safari/537.36"
    }

    private lateinit var botGuardHttp: BotGuardHttp

    // ── state ────────────────────────────────────────────────────────
    private var appContext: Context? = null
    @Volatile
    private var permanentlyBroken = false

    private val mutex = Mutex()
    private var engine: BotGuardEngine? = null
    private var engineSessionId: String? = null
    private var engineNetwork: YoutubeiNetworkConfiguration? = null
    private var engineCookie: String? = null
    private var cachedSessionToken: String? = null
    private var engineReady = false
    private var engineGeneration = 0L
    private var untrustedSearchFailedAt: Long? = null

    /**
     * LRU cache for per-video player tokens.
     * Key: videoId, Value: token string.
     * Avoids redundant mints when the same video is played multiple times.
     */
    private val playerTokenCache: LinkedHashMap<String, String> =
        object : LinkedHashMap<String, String>(0, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > PLAYER_TOKEN_CACHE_SIZE
        }

    // ── public API ───────────────────────────────────────────────────

    /** Call once from `Application.onCreate()`. */
    fun initialize(context: Context) {
        appContext = context.applicationContext
        botGuardHttp = BotGuardHttp(
            PlaybackHttpClient(
                context.applicationContext,
                OkHttpClient
                    .Builder()
                    .callTimeout(20, TimeUnit.SECONDS)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build(),
            ),
            { clientUserAgent },
        )
        Timber.tag(TAG).d("Initialized")
    }

    /**
     * Pre-warm the BotGuard engine at app startup.
     * This bootstraps the WebView and generates the session token so that
     * the first real [mintToken] call is instant.
     *
     * Safe to call from a background coroutine. No-op if already warmed.
     */
    suspend fun preWarm(sessionId: String) {
        val ctx = appContext ?: return
        if (permanentlyBroken) return
        if (sessionId.isBlank()) return

        try {
            withTimeout(COLD_START_TIMEOUT_MS) {
                ensureEngineReady(ctx, sessionId)
            }
            Timber.tag(TAG).d("Pre-warm complete")
        } catch (timeout: TimeoutCancellationException) {
            Timber.tag(TAG).w("Pre-warm timed out after ${COLD_START_TIMEOUT_MS}ms")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Pre-warm failed (non-fatal)")
        }
    }

    /**
     * Mint a PoToken pair for the given [videoId] and [sessionId].
     *
     * Returns `null` when:
     * - [initialize] was never called
     * - The system has no usable WebView
     * - BotGuard bootstrap timed out
     * - The WebView is permanently broken
     *
     * This is a **suspend function** — never blocks the calling thread.
     * Call from a coroutine context (e.g. `Dispatchers.IO`).
     */
    suspend fun mintToken(
        videoId: String,
        sessionId: String,
    ): PoTokenResult? {
        val ctx =
            appContext ?: run {
                Timber.tag(TAG).w("initialize() not called")
                return null
            }
        if (permanentlyBroken) return null

        return mutex.withLock {
            mintTokenLocked(
                ctx = ctx,
                videoId = videoId,
                sessionId = sessionId,
            )
        }
    }

    suspend fun mintRequiredToken(
        videoId: String,
        sessionId: String,
    ): PoTokenResult {
        val ctx = appContext ?: throw PoTokenException("Token generator is not initialized")
        if (permanentlyBroken) throw BrokenWebViewException("Token generation requires a usable system WebView")
        require(videoId.isNotBlank() && sessionId.isNotBlank())
        return withTimeoutOrNull(COLD_START_TIMEOUT_MS * 2L) {
            mutex.withLock {
                mintTokenOrThrowLocked(ctx, videoId, sessionId)
            }
        } ?: throw SocketTimeoutException("Timed out waiting for the playback token engine")
    }

    suspend fun mintToken(
        videoId: String,
        sessionId: String,
        maximumWaitMillis: Long,
    ): PoTokenResult? {
        if (maximumWaitMillis <= 0L) return null
        val ctx =
            appContext ?: run {
                Timber.tag(TAG).w("initialize() not called")
                return null
            }
        if (permanentlyBroken) return null

        val deadline = SystemClock.elapsedRealtime() + maximumWaitMillis
        val acquired =
            withTimeoutOrNull(maximumWaitMillis) {
                mutex.lock()
                true
            } ?: false
        if (!acquired) {
            Timber.tag(TAG).w(
                "Token generation exceeded ${maximumWaitMillis}ms while waiting for the engine",
            )
            return null
        }

        return try {
            val remainingMillis = deadline - SystemClock.elapsedRealtime()
            if (remainingMillis <= 0L) {
                Timber.tag(TAG).w(
                    "Token generation exceeded ${maximumWaitMillis}ms stream resolution budget",
                )
                null
            } else {
                mintTokenLocked(
                    ctx = ctx,
                    videoId = videoId,
                    sessionId = sessionId,
                    maximumOperationMillis = remainingMillis,
                )
            }
        } finally {
            mutex.unlock()
        }
    }

    /**
     * Release the WebView to free memory (~50 MB).
     * Call from `onTrimMemory(TRIM_MEMORY_UI_HIDDEN)` or similar.
     * The engine is recreated on the next [mintToken] call.
     */
    suspend fun onAppBackgrounded() {
        mutex.withLock {
            if (engine != null) {
                Timber.tag(TAG).d("Releasing engine (app backgrounded)")
                destroyEngineLocked()
            }
        }
    }

    /**
     * Invalidate all cached tokens.
     * Call when the user logs out or auth state changes.
     */
    suspend fun invalidateAll() {
        mutex.withLock {
            playerTokenCache.clear()
            destroyEngineLocked()
        }
    }

    suspend fun discardMinter(generation: Long) {
        mutex.withLock {
            if (engine == null || engineGeneration != generation) return@withLock
            Timber.tag(TAG).w("Discarding token generator %d after YouTube rejected its playback tokens", generation)
            playerTokenCache.clear()
            destroyEngineLocked()
        }
    }

    // ── internal ─────────────────────────────────────────────────────

    private suspend fun ensureEngineReady(
        ctx: Context,
        sessionId: String,
    ) {
        getOrCreateEngine(
            ctx = ctx,
            sessionId = sessionId,
        )
    }

    private suspend fun mintTokenInternalLocked(
        ctx: Context,
        videoId: String,
        sessionId: String,
    ): PoTokenResult {
        val (eng, sessionTok) =
            getOrCreateEngineLocked(
                ctx = ctx,
                sessionId = sessionId,
            )
        val playerTok = eng.mint(videoId)
        if (!isEngineReadyForSession(sessionId)) {
            throw ConnectException("Playback network or account changed during token generation")
        }
        return PoTokenResult(
            playerToken = playerTok,
            sessionToken = sessionTok,
            minterGeneration = engineGeneration,
        )
    }

    private suspend fun mintTokenLocked(
        ctx: Context,
        videoId: String,
        sessionId: String,
        maximumOperationMillis: Long? = null,
    ): PoTokenResult? =
        try {
            mintTokenOrThrowLocked(ctx, videoId, sessionId, maximumOperationMillis)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Timber.tag(TAG).e(failure, "Token generation failed")
            null
        }

    private suspend fun mintTokenOrThrowLocked(
        ctx: Context,
        videoId: String,
        sessionId: String,
        maximumOperationMillis: Long? = null,
    ): PoTokenResult {
        if (permanentlyBroken) throw BrokenWebViewException("Token generation requires a usable system WebView")
        if (isEngineReadyForSession(sessionId)) {
            val cachedPlayer = playerTokenCache[videoId]
            val sessionToken = cachedSessionToken
            if (cachedPlayer != null && sessionToken != null) {
                Timber.tag(TAG).d("Cache hit for $videoId")
                return PoTokenResult(
                    playerToken = cachedPlayer,
                    sessionToken = sessionToken,
                    minterGeneration = engineGeneration,
                )
            }
        }

        val defaultTimeout =
            if (isEngineReadyForSession(sessionId)) {
                WARM_TIMEOUT_MS
            } else {
                COLD_START_TIMEOUT_MS
            }
        val timeout =
            maximumOperationMillis?.let { minOf(defaultTimeout, it) }
                ?: defaultTimeout
        return try {
            withTimeoutOrNull(timeout) {
                mintTokenInternalLocked(
                    ctx = ctx,
                    videoId = videoId,
                    sessionId = sessionId,
                ).also { result ->
                    playerTokenCache[videoId] = result.playerToken
                }
            } ?: throw SocketTimeoutException("Playback token generation timed out after ${timeout}ms")
        } catch (failure: Exception) {
            resetEngineAfterInterruptedMint()
            if (failure is BrokenWebViewException) permanentlyBroken = true
            throw failure
        }
    }

    private suspend fun resetEngineAfterInterruptedMint() {
        withContext(NonCancellable) {
            destroyEngineLocked()
        }
    }

    private suspend fun getOrCreateEngine(
        ctx: Context,
        sessionId: String,
    ): Pair<BotGuardEngine, String> =
        mutex.withLock {
            getOrCreateEngineLocked(
                ctx = ctx,
                sessionId = sessionId,
            )
        }

    private suspend fun getOrCreateEngineLocked(
        ctx: Context,
        sessionId: String,
    ): Pair<BotGuardEngine, String> {
        val needsNew = !isEngineReadyForSession(sessionId)
        if (needsNew) {
            withContext(Dispatchers.Main) {
                engine?.close()
            }
            engine = null
            engineSessionId = null
            cachedSessionToken = null
            engineReady = false
            playerTokenCache.clear()

            val network = playbackNetworkConfiguration(ctx)
            val cookie = YouTube.currentPlaybackAuthState().cookie
            val newEngine = createTrustedEngine(ctx)
            val newSessionToken =
                try {
                    newEngine.mint(sessionId)
                } catch (error: Throwable) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        newEngine.close()
                    }
                    throw error
                }
            engine = newEngine
            engineSessionId = sessionId
            engineNetwork = network
            engineCookie = cookie
            cachedSessionToken = newSessionToken
            engineReady = true
            engineGeneration += 1
        }

        return Pair(
            requireNotNull(engine),
            requireNotNull(cachedSessionToken),
        )
    }

    private suspend fun createTrustedEngine(ctx: Context): BotGuardEngine {
        val searchStartedAt = SystemClock.elapsedRealtime()
        val maxAttempts = if (isUntrustedSearchCoolingDown(searchStartedAt)) 1 else MAX_TRUSTED_ENGINE_ATTEMPTS
        val held = ArrayList<BotGuardEngine>(2)
        var handedOver = false
        try {
            var trusted: BotGuardEngine? = null
            var created = 0
            for (attempt in 1..maxAttempts) {
                val candidate = createSearchCandidate(ctx, attempt, searchStartedAt) ?: break
                created = attempt
                held += candidate
                Timber.tag(TAG).d(
                    "Token generator candidate %d/%d has a %d byte integrity token (trusted=%s)",
                    attempt,
                    maxAttempts,
                    candidate.integritySizeBytes,
                    candidate.isTrusted,
                )
                if (candidate.isTrusted) {
                    trusted = candidate
                    break
                }
                retainSmallestIntegrityToken(held)
            }
            val chosen = trusted ?: held.first()
            if (trusted != null) {
                untrustedSearchFailedAt = null
            } else {
                if (maxAttempts > 1) untrustedSearchFailedAt = SystemClock.elapsedRealtime()
                Timber.tag(TAG).w(
                    "No trusted token generator among %d candidates; using the smallest integrity token (%d bytes)",
                    created,
                    chosen.integritySizeBytes,
                )
            }
            closeEngines(held.filter { it !== chosen })
            handedOver = true
            return chosen
        } finally {
            if (!handedOver) closeEngines(held)
        }
    }

    private suspend fun createSearchCandidate(
        ctx: Context,
        attempt: Int,
        searchStartedAt: Long,
    ): BotGuardEngine? {
        if (attempt == 1) return BotGuardEngine.create(ctx)
        val remainingMillis = TRUSTED_ENGINE_SEARCH_BUDGET_MS - (SystemClock.elapsedRealtime() - searchStartedAt)
        if (remainingMillis <= 0L) return null
        return try {
            withTimeoutOrNull(remainingMillis) { BotGuardEngine.create(ctx) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            Timber.tag(TAG).w(failure, "Token generator candidate %d failed", attempt)
            null
        }
    }

    private suspend fun retainSmallestIntegrityToken(held: MutableList<BotGuardEngine>) {
        val smallest = held.minByOrNull(BotGuardEngine::integritySizeBytes) ?: return
        closeEngines(held.filter { it !== smallest })
        held.retainAll { it === smallest }
    }

    private suspend fun closeEngines(engines: List<BotGuardEngine>) {
        if (engines.isEmpty()) return
        withContext(NonCancellable + Dispatchers.Main) {
            engines.forEach(BotGuardEngine::close)
        }
    }

    private fun isUntrustedSearchCoolingDown(now: Long): Boolean {
        val failedAt = untrustedSearchFailedAt ?: return false
        return now - failedAt < UNTRUSTED_SEARCH_COOLDOWN_MS
    }

    private fun isEngineReadyForSession(sessionId: String): Boolean =
        engineReady &&
            engineSessionId == sessionId &&
            engineNetwork == appContext?.let(::playbackNetworkConfiguration) &&
            engineCookie == YouTube.currentPlaybackAuthState().cookie &&
            cachedSessionToken != null &&
            engine?.isExpired == false

    private suspend fun destroyEngineLocked() {
        withContext(Dispatchers.Main) {
            engine?.close()
        }
        engine = null
        engineSessionId = null
        engineNetwork = null
        engineCookie = null
        cachedSessionToken = null
        engineReady = false
    }

    // ── WebView wrapper ──────────────────────────────────────────────

    private class BotGuardEngine private constructor(
        private val webView: WebView,
        private val readySignal: CancellableContinuation<BotGuardEngine>,
    ) {
        private val scope = MainScope()
        private val closed = AtomicBoolean(false)
        private val terminalErrorSignaled = AtomicBoolean(false)
        private val readyCompleted = AtomicBoolean(false)
        private val pendingMints =
            Collections.synchronizedMap(
                ArrayMap<String, CancellableContinuation<String>>(),
            )
        private lateinit var expiry: Instant

        @Volatile
        var integritySizeBytes: Int = Int.MAX_VALUE
            private set

        val isTrusted: Boolean get() = integritySizeBytes <= TRUSTED_INTEGRITY_TOKEN_MAX_BYTES

        val isExpired: Boolean get() = closed.get() || !Instant.now().isBefore(expiry)

        fun startBootstrap() {
            scope.launch(exceptionHandler) {
                val html =
                    withContext(Dispatchers.IO) {
                        webView.context.assets
                            .open("po_token.html")
                            .bufferedReader()
                            .use { it.readText() }
                    }
                val patched = html.replaceFirst("</script>", "\n$JS_BRIDGE.onPageLoaded()</script>")
                webView.loadDataWithBaseURL(
                    "https://www.youtube.com",
                    patched,
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        }

        @JavascriptInterface
        fun onPageLoaded() {
            dispatchBridgeCallback {
                Timber.tag(TAG).d("Page loaded — requesting page-bound attestation challenge")
                requestBotGuard(CHALLENGE_PAGE_URL) { body ->
                    val page = withContext(Dispatchers.Default) { parsePageChallenge(body) }
                    val interpreterUrl = page.challenge
                        .getJSONObject("interpreterUrl")
                        .getString("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue")
                        .let { if (it.startsWith("//")) "https:$it" else it }
                    requestBotGuard(interpreterUrl) { interpreter ->
                        if (interpreter.isBlank()) throw PoTokenException("Empty BotGuard interpreter")
                        page.challenge.put(
                            "interpreterJavascript",
                            JSONObject().put("privateDoNotAccessOrElseSafeScriptWrappedValue", interpreter),
                        )
                        webView.evaluateJavascript(
                            """
                            try {
                                globalThis.yt = { config_: ${page.configuration} };
                                var data = ${page.challenge};
                                runBotGuard(data).then(function(r) {
                                    this.webPoSignalOutput = r.webPoSignalOutput;
                                    $JS_BRIDGE.onBotGuardReady(r.botguardResponse);
                                }, function(e) {
                                    $JS_BRIDGE.onFatalError(e + "\n" + e.stack);
                                });
                            } catch(e) { $JS_BRIDGE.onFatalError(e + "\n" + e.stack); }
                            """.trimIndent(),
                            null,
                        )
                    }
                }
            }
        }

        @JavascriptInterface
        fun onBotGuardReady(botguardResponse: String) {
            dispatchBridgeCallback {
                Timber.tag(TAG).d("BotGuard executed — requesting integrity token from GenerateIT")
                requestBotGuard(GENERATE_IT_URL, JSONArray().put(REQUEST_KEY).put(botguardResponse).toString()) { body ->
                    try {
                        val integrity = parseIntegrityToken(body)
                        expiry = Instant.now().plusSeconds(integrity.lifetimeSeconds).minus(10, ChronoUnit.MINUTES)
                        integritySizeBytes = integrity.sizeBytes

                        webView.evaluateJavascript(
                            """
                            try {
                                this.integrityToken = ${integrity.bytesLiteral};
                                createPoTokenMinter(webPoSignalOutput, integrityToken).then(function() {
                                    $JS_BRIDGE.onMinterReady();
                                }).catch(function(e) {
                                    $JS_BRIDGE.onFatalError(e + "\n" + (e.stack || ''));
                                });
                            } catch(e) { $JS_BRIDGE.onFatalError(e + "\n" + e.stack); }
                            """.trimIndent(),
                            null,
                        )
                    } catch (e: Exception) {
                        Timber.tag(TAG).e(e, "parseIntegrityToken failed")
                        signalError(PoTokenException("GenerateIT parse failed: ${e.message}"))
                    }
                }
            }
        }

        @JavascriptInterface
        fun onMinterReady() {
            dispatchBridgeCallback {
                Timber.tag(TAG).d("Minter ready")
                resumeReady(this@BotGuardEngine)
            }
        }

        @JavascriptInterface
        fun onFatalError(error: String) {
            dispatchBridgeCallback {
                Timber.tag(TAG).e("Fatal JS error: $error")
                signalError(classifyJsError(error))
            }
        }

        suspend fun mint(identifier: String): String =
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    pendingMints[identifier] = cont
                    cont.invokeOnCancellation {
                        synchronized(pendingMints) {
                            if (pendingMints[identifier] === cont) {
                                pendingMints.remove(identifier)
                            }
                        }
                    }
                    val u8Arg = stringToJsUint8Array(identifier)
                    webView.evaluateJavascript(
                        """
                        try {
                            obtainPoToken($u8Arg).then(function(u8) {
                                $JS_BRIDGE.onMintOk("$identifier", u8.join(","));
                            }).catch(function(e) {
                                $JS_BRIDGE.onMintErr("$identifier", e + "\n" + (e.stack || ''));
                            });
                        } catch(e) { $JS_BRIDGE.onMintErr("$identifier", e + "\n" + e.stack); }
                        """.trimIndent(),
                        null,
                    )
                }
            }

        @JavascriptInterface
        fun onMintOk(
            identifier: String,
            csvBytes: String,
        ) {
            dispatchBridgeCallback {
                val base64 = commaSeparatedBytesToBase64(csvBytes)
                Timber.tag(TAG).d("Minted playback token (%d chars)", base64.length)
                pendingMints
                    .remove(identifier)
                    ?.let { continuation ->
                        continuation.resume(base64)
                    }
            }
        }

        @JavascriptInterface
        fun onMintErr(
            identifier: String,
            error: String,
        ) {
            dispatchBridgeCallback {
                Timber.tag(TAG).e("Mint failed for $identifier: $error")
                pendingMints
                    .remove(identifier)
                    ?.let { continuation ->
                        continuation.resumeWithException(classifyJsError(error))
                    }
            }
        }

        private val exceptionHandler = CoroutineExceptionHandler { _, t -> signalError(t) }

        private fun dispatchBridgeCallback(action: () -> Unit) {
            scope.launch(exceptionHandler) {
                if (!closed.get()) {
                    action()
                }
            }
        }

        @MainThread
        private fun signalError(error: Throwable) {
            if (!terminalErrorSignaled.compareAndSet(false, true)) return
            close()
            resumeReadyWithException(error)
        }

        private fun resumeReady(engine: BotGuardEngine) {
            if (!readyCompleted.compareAndSet(false, true)) return
            readySignal.resume(engine)
        }

        private fun resumeReadyWithException(error: Throwable) {
            if (!readyCompleted.compareAndSet(false, true)) return
            readySignal.resumeWithException(error)
        }

        private fun requestBotGuard(
            url: String,
            jsonBody: String? = null,
            onSuccess: suspend (String) -> Unit,
        ) {
            scope.launch(exceptionHandler) {
                onSuccess(botGuardHttp.fetch(url, jsonBody))
            }
        }

        @MainThread
        fun close() {
            if (!closed.compareAndSet(false, true)) return
            scope.cancel()
            val continuations =
                synchronized(pendingMints) {
                    pendingMints.values.toList().also {
                        pendingMints.clear()
                    }
                }
            continuations.forEach { continuation ->
                continuation.resumeWithException(PoTokenException("BotGuard engine closed"))
            }
            webView.clearHistory()
            webView.clearCache(true)
            webView.loadUrl("about:blank")
            webView.onPause()
            webView.removeAllViews()
            webView.destroy()
        }

        companion object {
            suspend fun create(context: Context): BotGuardEngine {
                return withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { cont ->
                        lateinit var engine: BotGuardEngine
                        val wv =
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.userAgentString = clientUserAgent
                                applyDesktopClientHints(settings)
                                settings.blockNetworkLoads = true
                                webChromeClient =
                                    object : WebChromeClient() {
                                        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                                            if (!engine.closed.get() && m.message().contains("Uncaught")) {
                                                val err = "\"${m.message()}\", ${m.sourceId()} (${m.lineNumber()})"
                                                engine.signalError(BrokenWebViewException(err))
                                            }
                                            return super.onConsoleMessage(m)
                                        }
                                    }
                                webViewClient =
                                    object : WebViewClient() {
                                        override fun onRenderProcessGone(
                                            view: WebView,
                                            detail: android.webkit.RenderProcessGoneDetail,
                                        ): Boolean {
                                            Timber.tag(TAG).w("WebView renderer gone (crashed=${detail.didCrash()})")
                                            engine.signalError(PoTokenException("WebView renderer process gone"))
                                            return true
                                        }
                                    }
                            }
                        engine = BotGuardEngine(wv, cont)
                        cont.invokeOnCancellation {
                            Handler(Looper.getMainLooper()).post(engine::close)
                        }
                        wv.addJavascriptInterface(engine, JS_BRIDGE)
                        engine.startBootstrap()
                    }
                }
            }

            private fun applyDesktopClientHints(settings: WebSettings) {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                    try {
                        val metadata =
                            UserAgentMetadata
                                .Builder(WebSettingsCompat.getUserAgentMetadata(settings))
                                .setMobile(false)
                                .setPlatform("Linux")
                                .setPlatformVersion("")
                                .setModel("")
                                .apply {
                                    if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA_FORM_FACTORS)) {
                                        setFormFactors(listOf(UserAgentMetadata.FORM_FACTOR_DESKTOP))
                                    }
                                }.build()
                        WebSettingsCompat.setUserAgentMetadata(settings, metadata)
                    } catch (failure: Exception) {
                        Timber.tag(TAG).w(failure, "Unable to align user-agent client hints with the desktop user agent")
                    }
                }
            }
        }
    }
}
