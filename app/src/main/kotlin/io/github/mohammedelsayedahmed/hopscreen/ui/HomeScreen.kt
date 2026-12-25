package io.github.mohammedelsayedahmed.hopscreen.ui

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.tracked
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ActivityLog
import io.github.mohammedelsayedahmed.hopscreen.car.CarIdentityFinder
import io.github.mohammedelsayedahmed.hopscreen.connection.CarIdentity
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.aa.AndroidAutoServer
import io.github.mohammedelsayedahmed.hopscreen.connection.CarLink
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionSnapshot
import io.github.mohammedelsayedahmed.hopscreen.connection.ConnectionStateHolder
import io.github.mohammedelsayedahmed.hopscreen.connection.WirelessPhase
import io.github.mohammedelsayedahmed.hopscreen.diagnostics.DiagnosticLogger
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStart
import io.github.mohammedelsayedahmed.hopscreen.service.LinkServiceStarter
import io.github.mohammedelsayedahmed.hopscreen.service.UsbLinkForegroundService
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SERVER_POLL_MS = 2_000L

/** True while the screen is resumed: polls the head unit server every 2 s. */
@Composable
fun rememberServerRunning(): Boolean {
    var running by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                running = withContext(Dispatchers.IO) { AndroidAutoServer.isRunning() }
                delay(SERVER_POLL_MS)
            }
        }
    }
    return running
}

@Composable
internal fun rememberConnection(): ConnectionSnapshot {
    var snapshot by remember { mutableStateOf(ConnectionStateHolder.snapshot) }
    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        val listener: (ConnectionSnapshot) -> Unit = { s -> main.post { snapshot = s } }
        ConnectionStateHolder.addListener(listener)
        snapshot = ConnectionStateHolder.snapshot // a change before the listener started
        onDispose { ConnectionStateHolder.removeListener(listener) }
    }
    return snapshot
}

/** Starts the wireless search: the remembered car, or [address] when the driver picked one. */
fun startWireless(context: Context, address: String? = null, name: String? = null) {
    val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_START_WIRELESS)
    if (address != null) intent.putExtra(UsbLinkForegroundService.EXTRA_CAR_ADDRESS, address).putExtra(UsbLinkForegroundService.EXTRA_CAR_NAME, name)
    // Android can refuse this start while no app screen is in front; the starter keeps it and makes it later (#145).
    LinkServiceStarter.start(context, LinkServiceStart.Kind.WIRELESS, intent)
}

private fun retryWireless(context: Context, connection: ConnectionSnapshot) {
    val car = carToRetry(connection, AppSettings.wirelessCar(context))
    startWireless(context, car?.address, car?.name)
}

private fun stopLink(context: Context) {
    context.startService(Intent(context, UsbLinkForegroundService::class.java).setAction(UsbLinkForegroundService.ACTION_STOP))
}

/** What the car's screen shows in each state; a linked car's picture comes from [linkedHome]. */
fun carView(state: HomeState): CarView = when (state) {
    HomeState.SEARCHING, HomeState.CONNECTING -> CarView.SEARCHING
    else -> CarView.OFF
}

@Composable
fun HomeScreen(onOpenSettings: () -> Unit, onOpenNearby: () -> Unit) {
    val context = LocalContext.current
    val serverRunning = rememberServerRunning()
    val connection = rememberConnection()
    val searchName = carToRetry(connection, AppSettings.wirelessCar(context))?.name
    HomeContent(serverRunning, connection, searchName, onOpenSettings, onOpenNearby)
}

/** Home for one state of the link; it reads nothing itself, so previews can show every state. */
@Composable
fun HomeContent(
    serverRunning: Boolean,
    connection: ConnectionSnapshot,
    searchName: String?,
    onOpenSettings: () -> Unit,
    onOpenNearby: () -> Unit,
) {
    val carConnected = connection.phase.isCarConnected()
    val state = homeState(serverRunning, carConnected, connection.wireless)
    val carName = connection.carName ?: searchName ?: stringResource(R.string.state_connected)
    var editingName by remember { mutableStateOf(false) }
    val identity = connection.carIdentity
    if (editingName && identity != null) {
        CarNameDialog(connection.carName, identity) { editingName = false }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Dash.Background)
            .systemBarsPadding(),
    ) {
        DashTopBar(onOpenSettings)
        // The picture and the card sit in the middle of the space; on a small screen they scroll.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(8.dp))
            val linked = linkedHome(connection.phase, carKind(connection), connection.carShowsPicture).takeIf { state == HomeState.CONNECTED }
            val view = linked?.picture ?: carView(state)
            val screenLabel = when {
                linked != null -> linked.pictureLabel?.let { stringResource(it) } ?: stringResource(R.string.car_screen_aa)
                state == HomeState.SEARCHING -> stringResource(R.string.ring_searching)
                state == HomeState.CONNECTING -> stringResource(R.string.ring_connecting)
                else -> stringResource(R.string.state_not_connected)
            }
            CarScreenPicture(view, screenLabel, Modifier.padding(horizontal = 12.dp))
            Spacer(Modifier.height(4.dp))
            // Screen readers skip the picture, so the caption also says what the picture shows.
            val caption = stringResource(linked?.caption ?: R.string.home_car_caption)
            Text(
                caption, color = Dash.Muted, fontSize = 12.sp,
                modifier = Modifier.semantics { contentDescription = "$caption: $screenLabel" },
            )
            Spacer(Modifier.height(20.dp))
            StatusCard(state, connection, carName, searchName, serverRunning, carConnected) { editingName = true }
            Spacer(Modifier.height(16.dp))
        }
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HomeActions(state, connection, onOpenNearby) { editingName = true }
            SendLogsLink("home.send_logs")
            Byline(Modifier.padding(top = 4.dp))
        }
    }
}

/** The state in words, any next hint, and one chip per part of the link. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusCard(
    state: HomeState,
    connection: ConnectionSnapshot,
    carName: String,
    searchName: String?,
    serverRunning: Boolean,
    carConnected: Boolean,
    onChangeName: () -> Unit,
) {
    val context = LocalContext.current
    // A linked car does not yet show the picture: see linkedHome.
    val linked = linkedHome(connection.phase, carKind(connection), connection.carShowsPicture).takeIf { state == HomeState.CONNECTED }
    val title = when (state) {
        HomeState.READY -> stringResource(R.string.home_ready_title)
        HomeState.NEEDS_TAP -> stringResource(R.string.home_needs_tap_title)
        HomeState.CONNECTED -> when (linked?.title) {
            LinkedTitle.CONNECTED_TO ->
                (connection.carName ?: searchName)?.let { stringResource(R.string.home_linked_to, it) } ?: stringResource(R.string.home_connected_title)
            else -> carName
        }
        HomeState.SEARCHING, HomeState.CONNECTING -> searchName ?: stringResource(R.string.nearby_your_car)
        HomeState.NOT_FOUND -> if (connection.wireless == WirelessPhase.FAILED) {
            stringResource(R.string.home_failed_title, searchName ?: "")
        } else {
            stringResource(R.string.home_not_found_title)
        }
        HomeState.WIFI_OFF -> stringResource(R.string.home_wifi_off_title)
    }
    val body = when (state) {
        HomeState.READY -> R.string.home_ready_body
        HomeState.NEEDS_TAP -> R.string.home_needs_tap_body
        HomeState.CONNECTED -> linked?.body ?: R.string.home_connected_body
        HomeState.SEARCHING -> R.string.home_searching_body
        HomeState.CONNECTING -> R.string.home_connecting_body
        HomeState.NOT_FOUND -> R.string.home_not_found_body
        HomeState.WIFI_OFF -> R.string.home_wifi_off_body
    }
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(Dash.Tile).border(1.dp, Dash.TileBorder, CardShape).padding(20.dp),
    ) {
        Text(title, color = Dash.Text, fontSize = 22.sp, lineHeight = 28.sp, modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(4.dp))
        Text(stringResource(body), color = Dash.Secondary, fontSize = 15.sp, lineHeight = 21.sp)
        linked?.hint?.let {
            Spacer(Modifier.height(6.dp))
            Text(stringResource(it), color = Dash.Muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
        val identity = connection.carIdentity
        val name = connection.carName
        if (state == HomeState.CONNECTED && identity != null && !identity.confirmed && name != null) {
            Spacer(Modifier.height(16.dp))
            CarConfirmTile(name, onYes = { CarIdentityFinder.confirm(context) }, onChange = onChangeName)
        }
        if (state == HomeState.NEEDS_TAP) {
            Spacer(Modifier.height(16.dp))
            MenuHint(stringResource(R.string.menu_start_server))
        }
        if (state == HomeState.NOT_FOUND) {
            connection.suggestion?.let { found ->
                Spacer(Modifier.height(16.dp))
                SuggestionTile(found.name) { startWireless(context, found.address, found.name) }
            }
        }
        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(
                painterResource(R.drawable.ic_server),
                stringResource(R.string.tile_server),
                if (serverRunning) Chip.ON else Chip.ALERT,
                stringResource(if (serverRunning) R.string.state_running else R.string.state_off),
            )
            val cable = carConnected && connection.link == CarLink.CABLE
            StatusChip(
                painterResource(if (cable) R.drawable.ic_usb else R.drawable.ic_wifi),
                stringResource(
                    when {
                        !carConnected -> R.string.tile_link
                        cable -> R.string.link_cable_short
                        else -> R.string.link_wireless_short
                    },
                ),
                when {
                    carConnected -> Chip.ON
                    state == HomeState.WIFI_OFF -> Chip.ALERT
                    else -> Chip.OFF
                },
                stringResource(
                    when {
                        carConnected -> R.string.state_connected
                        state == HomeState.WIFI_OFF -> R.string.ring_wifi_off
                        else -> R.string.state_not_connected
                    },
                ),
            )
            StatusChip(
                painterResource(R.drawable.ic_car),
                stringResource(R.string.tile_car),
                if (carConnected) Chip.ON else Chip.OFF,
                stringResource(if (carConnected) R.string.state_connected else R.string.state_not_connected),
            )
        }
    }
}

/** The main and secondary actions; each state offers its own next step. */
@Composable
private fun HomeActions(state: HomeState, connection: ConnectionSnapshot, onOpenNearby: () -> Unit, onChangeName: () -> Unit) {
    val context = LocalContext.current
    when (state) {
        HomeState.READY -> PrimaryButton(stringResource(R.string.home_connect_wireless), "home.connect_wireless", onOpenNearby)
        HomeState.SEARCHING, HomeState.CONNECTING -> DashLink(stringResource(R.string.home_use_another_car), "home.use_another_car", onClick = onOpenNearby)
        HomeState.CONNECTED -> {
            // Once the driver answered "Is this your car?", the name stays one tap away.
            val identity = connection.carIdentity
            if (identity != null && identity.confirmed) {
                val label = if (connection.carName != null) R.string.car_name_change else R.string.car_name_add
                DashLink(stringResource(label), "home.car_name_change", onClick = onChangeName)
            }
            if (connection.link == CarLink.WIRELESS) DashLink(stringResource(R.string.home_disconnect), "home.disconnect") { stopLink(context) }
        }
        HomeState.NEEDS_TAP -> PrimaryButton(stringResource(R.string.open_aa), "home.open_android_auto", { AndroidAutoServer.openSettings(context) })
        HomeState.NOT_FOUND -> {
            PrimaryButton(stringResource(R.string.home_try_again), "home.try_again", { retryWireless(context, connection) })
            DashLink(stringResource(R.string.home_choose_car), "home.choose_car", onClick = onOpenNearby)
        }
        HomeState.WIFI_OFF -> {
            PrimaryButton(stringResource(R.string.home_wifi_settings), "home.wifi_settings", { context.startActivity(Intent(Settings.Panel.ACTION_WIFI)) })
            DashLink(stringResource(R.string.home_try_again), "home.try_again_link") { retryWireless(context, connection) }
        }
    }
}

/** Zips the logs and opens the share sheet, so a tester far away can send them over any chat app. */
@Composable
fun SendLogsLink(log: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DashLink(stringResource(R.string.home_send_logs), log, modifier) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { DiagnosticLogger(context, "app").shareAllLogsIntent() } }
                .onSuccess {
                    context.startActivity(Intent.createChooser(it, null))
                    io.github.mohammedelsayedahmed.hopscreen.usage.Usage.logsShared()
                }
                .onFailure {
                    // The screen left mid-export: the scope cancels the work. That is not an error, so no toast and no log line.
                    if (it is kotlin.coroutines.cancellation.CancellationException) throw it
                    DiagnosticLogger(context, "app").error("export failed: $it")
                    Toast.makeText(context, R.string.home_logs_failed, Toast.LENGTH_LONG).show()
                }
        }
    }
}

/** A device with the remembered car's name, one tap away. */
@Composable
private fun SuggestionTile(name: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(Dash.Raised)
            .clickable(onClick = tracked("home.suggested_car", action = onClick))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Text)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.home_found_nearby, name), color = Dash.Text, fontSize = 15.sp)
    }
}

/** "Is this your car?" under the status, the first time the app names a car. It never holds up the link. */
@Composable
private fun CarConfirmTile(name: String, onYes: () -> Unit, onChange: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Dash.Raised).padding(14.dp)) {
        Text(stringResource(R.string.car_confirm_question), color = Dash.Secondary, fontSize = 14.sp)
        Spacer(Modifier.height(2.dp))
        Text(name, color = Dash.Text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton(stringResource(R.string.car_confirm_yes), "home.car_confirm_yes", onYes, Modifier.weight(1f))
            SecondaryButton(stringResource(R.string.car_confirm_change), "home.car_confirm_change", onChange, Modifier.weight(1f))
        }
    }
}

/** The driver's own name for this car; an empty name goes back to the name from the car. */
@Composable
private fun CarNameDialog(current: String?, identity: CarIdentity, onDone: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(current.orEmpty()) }
    LaunchedEffect(Unit) { ActivityLog.dialog("car_name") }
    AlertDialog(
        onDismissRequest = {
            ActivityLog.dialog("car_name", "cancel")
            onDone()
        },
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Secondary,
        title = { Text(stringResource(R.string.car_name_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(MAX_CAR_NAME) }, // tap logged by Save and Cancel; typed text is never logged
                    label = { Text(stringResource(R.string.car_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Dash.Text,
                        unfocusedTextColor = Dash.Text,
                        focusedBorderColor = Dash.Text,
                        unfocusedBorderColor = Dash.Dim,
                        focusedLabelColor = Dash.Secondary,
                        unfocusedLabelColor = Dash.Muted,
                        cursorColor = Dash.Text,
                    ),
                )
                if (identity.fromUser) {
                    Spacer(Modifier.height(8.dp))
                    DashLink(stringResource(R.string.car_name_use_car), "home.car_name_use_car") {
                        CarIdentityFinder.setUserName(context, null)
                        onDone()
                    }
                }
            }
        },
        confirmButton = {
            // Typed text is personal, so only its length goes to the log.
            TextButton(onClick = tracked("home.car_name_save", "name_length=${text.trim().length}") {
                CarIdentityFinder.setUserName(context, text)
                onDone()
            }) { Text(stringResource(R.string.car_name_save), color = Dash.Text) }
        },
        dismissButton = {
            TextButton(onClick = tracked("home.car_name_cancel", action = onDone)) {
                Text(stringResource(R.string.car_name_cancel), color = Dash.Secondary)
            }
        },
    )
}

private const val MAX_CAR_NAME = 40
