package com.linuxkernel44.openscreener.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.linuxkernel44.openscreener.R
import com.linuxkernel44.openscreener.core.Backend
import com.linuxkernel44.openscreener.core.Gesture
import com.linuxkernel44.openscreener.core.Prefs
import com.linuxkernel44.openscreener.engine.EngineState
import com.linuxkernel44.openscreener.engine.KeyService
import com.linuxkernel44.openscreener.engine.Status
import com.linuxkernel44.openscreener.priv.ShizukuShell
import rikka.shizuku.Shizuku
import java.util.Date
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { OxygenTheme { HomeScreen() } }
    }

    override fun onResume() {
        super.onResume()
        KeyService.sync(this)
    }
}

private fun gestureName(gesture: Gesture): Int = when (gesture) {
    Gesture.SINGLE -> R.string.gesture_single
    Gesture.DOUBLE -> R.string.gesture_double
    Gesture.TRIPLE -> R.string.gesture_triple
    Gesture.LONG -> R.string.gesture_long
}

// The permission is only requested on the versions that have it.
@SuppressLint("InlinedApi")
@Composable
private fun HomeScreen() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    // Preferences are not observable: bump this after each change to redraw.
    var revision by remember { mutableIntStateOf(0) }
    fun changed(restart: Boolean = false) {
        revision++
        if (restart) KeyService.sync(context)
    }

    val status by EngineState.status.collectAsStateWithLifecycle()
    val lastPress by EngineState.lastPress.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<Gesture?>(null) }
    var notificationsGranted by remember { mutableStateOf(true) }
    var shizukuNeedsPermission by remember { mutableStateOf(false) }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsGranted = it
        changed(restart = true)
    }

    LifecycleResumeEffect(revision, status) {
        // Before Android 13 there is nothing to ask for.
        notificationsGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        shizukuNeedsPermission = ShizukuShell.isRunning() && !ShizukuShell.hasPermission()
        onPauseOrDispose {}
    }

    revision.let { _ ->
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // Before the scroll, so that content never slides under the status bar.
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding(),
        ) {
            Text(
                stringResource(R.string.app_name),
                modifier = Modifier.padding(start = 28.dp, top = 48.dp, bottom = 20.dp),
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 34.sp,
                fontWeight = FontWeight.Medium,
            )

            Group {
                SwitchRow(
                    stringResource(KeyService.statusTitle(status)),
                    KeyService.statusDetail(context, status),
                    checked = prefs.enabled,
                ) { enabled ->
                    prefs.enabled = enabled
                    changed(restart = true)
                    if (enabled && !notificationsGranted) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
            lastPress?.let { press ->
                val time = DateFormat.getTimeFormat(context).format(Date(press.time))
                SectionNote(
                    stringResource(
                        if (press.failed) R.string.last_press_failed else R.string.last_press,
                        stringResource(gestureName(press.gesture)),
                        time,
                    ),
                )
            }

            val rootMissing = prefs.enabled && prefs.backend == Backend.ROOT &&
                (status == Status.NoBackend || (status as? Status.Listening)?.fallback == true)
            if (shizukuNeedsPermission || rootMissing || !notificationsGranted) {
                SectionTitle(stringResource(R.string.section_setup))
                Group {
                    if (shizukuNeedsPermission) {
                        SettingRow(
                            stringResource(R.string.setup_shizuku),
                            stringResource(R.string.setup_shizuku_summary),
                            onClick = { runCatching { Shizuku.requestPermission(0) } },
                            trailing = { Chevron() },
                        )
                    }
                    if (rootMissing) {
                        SettingRow(
                            stringResource(R.string.setup_root),
                            stringResource(R.string.setup_root_summary),
                            onClick = { changed(restart = true) },
                            trailing = { Chevron() },
                        )
                    }
                    if (!notificationsGranted) {
                        SettingRow(
                            stringResource(R.string.setup_notifications),
                            stringResource(R.string.setup_notifications_summary),
                            onClick = { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            trailing = { Chevron() },
                        )
                    }
                }
            }

            SectionTitle(stringResource(R.string.section_key))
            Group {
                Gesture.entries.forEachIndexed { index, gesture ->
                    if (index > 0) RowDivider()
                    SettingRow(
                        stringResource(gestureName(gesture)),
                        actionLabel(context, prefs.action(gesture)),
                        onClick = { editing = gesture },
                        trailing = { Chevron() },
                    )
                }
            }
            SectionNote(stringResource(R.string.recording_note))

            SectionTitle(stringResource(R.string.section_method))
            Group {
                RadioRow(
                    stringResource(R.string.method_root),
                    stringResource(R.string.method_root_summary),
                    selected = prefs.backend == Backend.ROOT,
                ) {
                    prefs.backend = Backend.ROOT
                    changed(restart = true)
                }
                RowDivider()
                RadioRow(
                    stringResource(R.string.method_shizuku),
                    stringResource(R.string.method_shizuku_summary),
                    selected = prefs.backend == Backend.SHIZUKU,
                ) {
                    prefs.backend = Backend.SHIZUKU
                    changed(restart = true)
                    if (shizukuNeedsPermission) runCatching { Shizuku.requestPermission(0) }
                }
            }
            SectionNote(stringResource(R.string.method_note))
            if ((status as? Status.Listening)?.root == false) {
                SectionNote(
                    stringResource(R.string.setup_tile) + ". " + stringResource(R.string.setup_tile_summary) + ".",
                )
            }

            SectionTitle(stringResource(R.string.section_screenshot))
            Group {
                RadioRow(
                    stringResource(R.string.screenshot_native),
                    stringResource(R.string.screenshot_native_summary),
                    selected = !prefs.silentScreenshot,
                ) {
                    prefs.silentScreenshot = false
                    changed()
                }
                RowDivider()
                RadioRow(
                    stringResource(R.string.screenshot_silent),
                    stringResource(R.string.screenshot_silent_summary),
                    selected = prefs.silentScreenshot,
                ) {
                    prefs.silentScreenshot = true
                    changed()
                }
            }

            SectionTitle(stringResource(R.string.section_feel))
            Group {
                var window by remember { mutableIntStateOf(prefs.windowMs) }
                SettingRow(
                    stringResource(R.string.delay),
                    stringResource(R.string.delay_summary),
                    trailing = {
                        Text(
                            stringResource(R.string.delay_value, window),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    },
                )
                Slider(
                    value = window.toFloat(),
                    onValueChange = { window = (it / 25).roundToInt() * 25 },
                    onValueChangeFinished = { prefs.windowMs = window },
                    valueRange = Prefs.MIN_WINDOW_MS.toFloat()..Prefs.MAX_WINDOW_MS.toFloat(),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                RowDivider()
                SwitchRow(stringResource(R.string.haptic), checked = prefs.haptic) {
                    prefs.haptic = it
                    changed()
                }
            }

            SectionNote(stringResource(R.string.footer))
            Spacer(Modifier.height(32.dp))
        }
    }

    editing?.let { gesture ->
        ActionPicker(
            title = stringResource(gestureName(gesture)),
            current = prefs.action(gesture),
            onPick = {
                prefs.setAction(gesture, it)
                editing = null
                changed()
            },
            onDismiss = { editing = null },
        )
    }
}
