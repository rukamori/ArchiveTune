/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.logcat.floating

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.MainActivity
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.logcat.ClearLogcatUseCase
import moe.rukamori.archivetune.logcat.FilterLogcatUseCase
import moe.rukamori.archivetune.logcat.LogcatLevel
import moe.rukamori.archivetune.logcat.LogcatRecord
import moe.rukamori.archivetune.logcat.ObserveLogcatUseCase
import moe.rukamori.archivetune.ui.theme.ArchiveTuneTheme
import moe.rukamori.archivetune.viewmodels.LogcatUiEntries
import moe.rukamori.archivetune.viewmodels.toUiEntries
import timber.log.Timber
import javax.inject.Inject
import kotlin.math.roundToInt

@AndroidEntryPoint
class FloatingLogService :
    Service(),
    LifecycleOwner,
    SavedStateRegistryOwner {
    @Inject
    lateinit var observeLogcat: ObserveLogcatUseCase

    @Inject
    lateinit var filterLogcat: FilterLogcatUseCase

    @Inject
    lateinit var clearLogcat: ClearLogcatUseCase

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val windowManager by lazy { getSystemService(WindowManager::class.java) }
    private val records = MutableStateFlow<List<LogcatRecord>?>(null)
    private val selectedLevels = MutableStateFlow(LogcatLevel.entries.toSet())
    private val expandedEntryIds = MutableStateFlow<Set<String>>(emptySet())
    private val paused = MutableStateFlow(false)
    private val minimized = MutableStateFlow(false)
    private val failed = MutableStateFlow(false)
    private var observationJob: Job? = null
    private var windowView: View? = null
    private var windowWidth = 0
    private var windowHeight = 0

    private val uiState: StateFlow<FloatingLogUiState> by lazy {
        val content =
            combine(records, selectedLevels, expandedEntryIds) { currentRecords, levels, expandedIds ->
                FloatingLogContent(
                    entries =
                        currentRecords?.let {
                            filterLogcat(entries = it, query = "", levels = levels).toUiEntries(expandedIds)
                        },
                    selectedLevels = levels,
                    errorCount = currentRecords?.count { it.level == LogcatLevel.ERROR } ?: 0,
                )
            }.flowOn(Dispatchers.Default)
        combine(content, paused, minimized, failed) { currentContent, isPaused, isMinimized, hasFailed ->
            FloatingLogUiState(
                entries = currentContent.entries,
                selectedLevels = currentContent.selectedLevels,
                errorCount = currentContent.errorCount,
                isPaused = isPaused,
                isMinimized = isMinimized,
                hasFailed = hasFailed,
            )
        }.stateIn(
            scope = serviceScope,
            started = SharingStarted.Eagerly,
            initialValue =
                FloatingLogUiState(
                    entries = null,
                    selectedLevels = selectedLevels.value,
                    errorCount = 0,
                    isPaused = false,
                    isMinimized = false,
                    hasFailed = false,
                ),
        )
    }

    private val windowParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ActionShow) show() else close()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyWindowBounds()
    }

    override fun onDestroy() {
        removeWindow()
        serviceScope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    private fun show() {
        if (!enterForeground()) return
        if (!Settings.canDrawOverlays(this)) {
            Timber.w("Floating log window requires the overlay permission")
            close()
            return
        }
        if (windowView != null) {
            setMinimized(false)
            return
        }
        showWindow()
        observeLogs()
    }

    private fun enterForeground(): Boolean =
        try {
            ServiceCompat.startForeground(
                this,
                NotificationId,
                buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
            true
        } catch (exception: SecurityException) {
            Timber.e(exception, "Floating log window could not enter the foreground")
            close()
            false
        } catch (exception: IllegalStateException) {
            Timber.e(exception, "Floating log window could not enter the foreground")
            close()
            false
        }

    private fun buildNotification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                ChannelId,
                getString(R.string.floating_log_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val contentIntent =
            PendingIntent.getActivity(
                this,
                OpenRequestCode,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val closeIntent =
            PendingIntent.getService(
                this,
                CloseRequestCode,
                Intent(this, FloatingLogService::class.java).setAction(ActionClose),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, ChannelId)
            .setSmallIcon(R.drawable.manage_search)
            .setContentTitle(getString(R.string.floating_log_channel_name))
            .setContentText(getString(R.string.floating_log_notification_text))
            .setContentIntent(contentIntent)
            .addAction(R.drawable.close, getString(R.string.close), closeIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun showWindow() {
        val area = usableArea()
        minimized.value = false
        windowWidth = dp(DefaultWidthDp).coerceAtMost(area.width - dp(WindowMarginDp) * 2)
        windowHeight = dp(DefaultHeightDp).coerceAtMost(area.height * 3 / 5)
        windowParams.x = (area.width - windowWidth) / 2
        windowParams.y = dp(WindowMarginDp)
        val view =
            ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@FloatingLogService)
                setViewTreeSavedStateRegistryOwner(this@FloatingLogService)
                setContent {
                    ArchiveTuneTheme {
                        val state by uiState.collectAsStateWithLifecycle()
                        FloatingLogWindow(
                            state = state,
                            onMove = ::moveWindow,
                            onResize = ::resizeWindow,
                            onToggleLevel = ::toggleLevel,
                            onTogglePaused = ::togglePaused,
                            onClear = ::clear,
                            onMinimize = { setMinimized(true) },
                            onExpand = { setMinimized(false) },
                            onClose = ::close,
                            onRetry = ::observeLogs,
                            onCopy = ::copy,
                            onToggleExpanded = ::toggleExpanded,
                        )
                    }
                }
            }
        applyWindowBounds()
        windowManager.addView(view, windowParams)
        windowView = view
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    private fun observeLogs() {
        observationJob?.cancel()
        failed.value = false
        observationJob =
            serviceScope.launch {
                try {
                    observeLogcat().collect { entries ->
                        if (!paused.value) records.value = entries
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    Timber.e(throwable, "Floating log window could not read logs")
                    failed.value = true
                }
            }
    }

    private fun toggleLevel(level: LogcatLevel) {
        selectedLevels.update { levels -> if (level in levels) levels - level else levels + level }
    }

    private fun togglePaused() {
        paused.update { value -> !value }
    }

    private fun clear() {
        clearLogcat()
        records.value = emptyList()
        expandedEntryIds.value = emptySet()
    }

    private fun toggleExpanded(entryId: String) {
        expandedEntryIds.update { ids -> if (entryId in ids) ids - entryId else ids + entryId }
    }

    private fun copy(entryId: String) {
        val record = records.value?.firstOrNull { it.id == entryId } ?: return
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(null, record.message))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
        }
    }

    private fun setMinimized(value: Boolean) {
        minimized.value = value
        applyWindowBounds()
    }

    private fun moveWindow(
        deltaX: Float,
        deltaY: Float,
    ) {
        windowParams.x += deltaX.roundToInt()
        windowParams.y += deltaY.roundToInt()
        applyWindowBounds()
    }

    private fun resizeWindow(
        deltaX: Float,
        deltaY: Float,
    ) {
        val area = usableArea()
        windowWidth =
            (windowWidth + deltaX.roundToInt())
                .coerceAtMost(area.width - windowParams.x)
        windowHeight =
            (windowHeight + deltaY.roundToInt())
                .coerceAtMost(area.height - windowParams.y)
        applyWindowBounds()
    }

    private fun applyWindowBounds() {
        val area = usableArea()
        val width: Int
        val height: Int
        if (minimized.value) {
            width = dp(BubbleWidthDp)
            height = dp(BubbleHeightDp)
        } else {
            windowWidth = windowWidth.coerceIn(minOf(dp(MinWidthDp), area.width), area.width)
            windowHeight = windowHeight.coerceIn(minOf(dp(MinHeightDp), area.height), area.height)
            width = windowWidth
            height = windowHeight
        }
        windowParams.width = width
        windowParams.height = height
        windowParams.x = windowParams.x.coerceIn(0, (area.width - width).coerceAtLeast(0))
        windowParams.y = windowParams.y.coerceIn(0, (area.height - height).coerceAtLeast(0))
        val view = windowView ?: return
        if (view.isAttachedToWindow) windowManager.updateViewLayout(view, windowParams)
    }

    private fun usableArea(): Size =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val insets =
                metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
            Size(
                metrics.bounds.width() - insets.left - insets.right,
                metrics.bounds.height() - insets.top - insets.bottom,
            )
        } else {
            resources.displayMetrics.let { Size(it.widthPixels, it.heightPixels) }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    private fun removeWindow() {
        val view = windowView ?: return
        windowView = null
        runCatching { windowManager.removeViewImmediate(view) }
            .onFailure { Timber.w(it, "Failed to remove floating log window") }
    }

    private fun close() {
        observationJob?.cancel()
        removeWindow()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private data class FloatingLogContent(
        val entries: LogcatUiEntries?,
        val selectedLevels: Set<LogcatLevel>,
        val errorCount: Int,
    )

    companion object {
        private const val ActionShow = "moe.rukamori.archivetune.action.SHOW_FLOATING_LOG"
        private const val ActionClose = "moe.rukamori.archivetune.action.CLOSE_FLOATING_LOG"
        private const val ChannelId = "floating_debug_log"
        private const val NotificationId = 7301
        private const val OpenRequestCode = 7302
        private const val CloseRequestCode = 7303
        private const val DefaultWidthDp = 360
        private const val DefaultHeightDp = 420
        private const val MinWidthDp = 280
        private const val MinHeightDp = 280
        private const val BubbleWidthDp = 96
        private const val BubbleHeightDp = 56
        private const val WindowMarginDp = 12

        fun showIntent(context: Context): Intent =
            Intent(context, FloatingLogService::class.java).setAction(ActionShow)
    }
}
