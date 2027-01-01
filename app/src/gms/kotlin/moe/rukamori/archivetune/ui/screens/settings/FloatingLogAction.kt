/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.logcat.floating.FloatingLogService
import moe.rukamori.archivetune.ui.utils.isTvDevice

@Composable
fun FloatingLogAction(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    if (remember(context) { context.isTvDevice() }) return

    val scope = rememberCoroutineScope()
    val showWindow = {
        ContextCompat.startForegroundService(context, FloatingLogService.showIntent(context))
    }
    val showMessage: (Int) -> Unit = { messageResId ->
        scope.launch { snackbarHostState.showSnackbar(context.getString(messageResId)) }
    }
    val overlayPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Settings.canDrawOverlays(context)) {
                showWindow()
            } else {
                showMessage(R.string.floating_log_permission_required)
            }
        }

    IconButton(
        onClick = {
            if (Settings.canDrawOverlays(context)) {
                showWindow()
            } else {
                try {
                    overlayPermissionLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.fromParts("package", context.packageName, null),
                        ),
                    )
                } catch (_: ActivityNotFoundException) {
                    showMessage(R.string.floating_log_unavailable)
                }
            }
        },
    ) {
        Icon(
            painter = painterResource(R.drawable.floating_window),
            contentDescription = stringResource(R.string.floating_log_open),
        )
    }
}
