package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AndroidAutoServer
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val STEPS = 4

private val SETUP_PERMISSIONS = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.RECORD_AUDIO)
}.toTypedArray()

private fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

fun permissionsGranted(context: Context): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (context.granted(Manifest.permission.ACCESS_COARSE_LOCATION) || context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) &&
        context.granted(Manifest.permission.RECORD_AUDIO)

private fun progress(context: Context, serverRunning: Boolean) = SetupProgress(
    permissionsGranted = permissionsGranted(context),
    devModeConfirmed = AppSettings.devModeConfirmed(context),
    serverRunning = serverRunning,
    carConnectedOnce = AppSettings.carConnectedOnce(context),
)

/** A guide with one page per step. It moves on by itself when the phone shows the step is done. */
@Composable
fun SetupScreen(onDone: () -> Unit, onOpenNearby: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(progress(context, serverRunning = false).currentStep()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // Re-check everything while visible: permissions change in system settings, the server in Android Auto.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                step = progress(context, running).currentStep()
                if (step == 5) {
                    AppSettings.setSetupComplete(context, true)
                    onDone()
                    return@repeatOnLifecycle
                }
                delay(2_000)
            }
        }
    }
    // The resume after the dialog re-runs the check above; this only marks that we asked.
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        ActivityLog.dialog("permissions", answers.entries.joinToString { "${it.key.substringAfterLast('.')}=${it.value}" })
        requested = true
    }
    LaunchedEffect(step) { ActivityLog.screen("setup.step${step.coerceIn(1, STEPS)}") }
    SetupContent(
        page = step.coerceIn(1, STEPS),
        onAllow = {
            if (requested) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } else {
                ActivityLog.dialog("permissions")
                askPermissions.launch(SETUP_PERMISSIONS)
            }
        },
        onOpenAa = { AndroidAutoServer.openSettings(context) },
        onDevDone = {
            AppSettings.setDevModeConfirmed(context, true)
            step = 3
        },
        onOpenNearby = onOpenNearby,
    )
}

/** One page of the guide; it reads nothing itself, so previews can show every page. */
@Composable
fun SetupContent(page: Int, onAllow: () -> Unit, onOpenAa: () -> Unit, onDevDone: () -> Unit, onOpenNearby: () -> Unit) {
    // Pages come in from the reading side's end, in both directions of text.
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1

    Surface(Modifier.fillMaxSize().background(Dash.Background), color = Color.Transparent, contentColor = Dash.Text) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.setup_title), color = Dash.Text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(R.string.setup_step, page, STEPS), color = Dash.Muted, fontSize = 13.sp)
                }
                SendLogsLink("setup.send_logs")
            }
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    (slideInHorizontally { forward * it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -forward * it / 4 } + fadeOut())
                },
                label = "step",
                modifier = Modifier.weight(1f),
            ) { shown ->
              BoxWithConstraints(Modifier.fillMaxSize()) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Spacer(Modifier.height(32.dp))
                    when (shown) {
                        1 -> PermissionsPicture()
                        2 -> DevModePicture()
                        3 -> ServerMenuPicture()
                        else -> CarScreenPicture(CarView.OFF, stringResource(R.string.state_not_connected), Modifier.padding(horizontal = 16.dp))
                    }
                    Spacer(Modifier.height(32.dp))
                    Text(
                        stringResource(stepTitle(shown)),
                        color = Dash.Text,
                        fontSize = 24.sp,
                        lineHeight = 30.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(stepBody(shown)), color = Dash.Secondary, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                }
              }
            }
            StepDots(page)
            // Room for two actions on every page, so the main button never moves under the thumb.
            Column(
                Modifier.fillMaxWidth().heightIn(min = 132.dp).padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (page) {
                    1 -> PrimaryButton(stringResource(R.string.setup_perm_button), "setup.allow_permissions", onAllow)
                    2 -> {
                        PrimaryButton(stringResource(R.string.open_aa), "setup.open_android_auto", onOpenAa)
                        DashLink(stringResource(R.string.setup_dev_done), "setup.developer_options_done", onClick = onDevDone)
                    }
                    3 -> PrimaryButton(stringResource(R.string.open_aa), "setup.open_android_auto", onOpenAa)
                    else -> PrimaryButton(stringResource(R.string.home_connect_wireless), "setup.connect_wireless", onOpenNearby)
                }
            }
            Byline(Modifier.fillMaxWidth().padding(bottom = 8.dp))
        }
    }
}

private fun stepTitle(step: Int) = when (step) {
    1 -> R.string.setup_perm_title
    2 -> R.string.setup_dev_title
    3 -> R.string.setup_server_title
    else -> R.string.setup_car_title
}

private fun stepBody(step: Int) = when (step) {
    1 -> R.string.setup_perm_body
    2 -> R.string.setup_dev_body
    3 -> R.string.setup_server_body
    else -> R.string.setup_car_body
}

/** Where the driver is in the guide; the step line above says the same in words. */
@Composable
private fun StepDots(current: Int) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (n in 1..STEPS) {
            Box(
                Modifier
                    .height(6.dp)
                    .width(if (n == current) 20.dp else 6.dp)
                    .background(if (n <= current) Dash.Text else Dash.Dim, CircleShape),
            )
        }
    }
}
