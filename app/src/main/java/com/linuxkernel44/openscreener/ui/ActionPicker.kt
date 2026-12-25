package com.linuxkernel44.openscreener.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.linuxkernel44.openscreener.R
import com.linuxkernel44.openscreener.core.Action
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AppEntry(val label: String, val component: String, val icon: Drawable)

private fun launchableApps(context: Context): List<AppEntry> {
    val packages = context.packageManager
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return packages.queryIntentActivities(launcher, 0)
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            AppEntry(
                it.loadLabel(packages).toString(),
                ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString(),
                it.loadIcon(packages),
            )
        }
        .sortedBy { it.label.lowercase() }
}

fun actionLabel(context: Context, action: Action): String = when (action.type) {
    Action.Type.NONE -> context.getString(R.string.action_none)
    Action.Type.SCREENSHOT -> context.getString(R.string.action_screenshot)
    Action.Type.RECORD_PANEL -> context.getString(R.string.action_record_panel)
    Action.Type.RECORD_NOW -> context.getString(R.string.action_record_now)
    Action.Type.TORCH -> context.getString(R.string.action_torch)
    Action.Type.OPEN_APP -> {
        val name = runCatching {
            val component = ComponentName.unflattenFromString(action.argument)!!
            context.packageManager.getActivityInfo(component, 0)
                .loadLabel(context.packageManager).toString()
        }.getOrDefault(action.argument)
        context.getString(R.string.action_open_named, name)
    }
    Action.Type.SHELL -> context.getString(R.string.action_shell_named, action.argument)
}

private fun typeLabel(type: Action.Type): Int = when (type) {
    Action.Type.NONE -> R.string.action_none
    Action.Type.SCREENSHOT -> R.string.action_screenshot
    Action.Type.RECORD_PANEL -> R.string.action_record_panel
    Action.Type.RECORD_NOW -> R.string.action_record_now
    Action.Type.TORCH -> R.string.action_torch
    Action.Type.OPEN_APP -> R.string.action_open_app
    Action.Type.SHELL -> R.string.action_shell
}

private enum class Step { TYPES, APPS, SHELL }

/** Bottom sheet choosing the action of one gesture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionPicker(title: String, current: Action, onPick: (Action) -> Unit, onDismiss: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(Step.TYPES) }

    if (step == Step.SHELL) {
        var command by rememberSaveable(stateSaver = TextFieldValue.Saver) {
            val text = if (current.type == Action.Type.SHELL) current.argument else ""
            // Put the cursor after the existing command, ready to be completed or erased.
            mutableStateOf(TextFieldValue(text, TextRange(text.length)))
        }
        val focus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.action_shell)) },
            text = {
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    supportingText = { Text(stringResource(R.string.shell_hint)) },
                    // A command must reach the shell exactly as typed.
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                    ),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                // Composed with the field, so the requester is attached by now.
                LaunchedEffect(Unit) { focus.requestFocus() }
            },
            confirmButton = {
                TextButton(
                    enabled = command.text.isNotBlank(),
                    onClick = { onPick(Action(Action.Type.SHELL, command.text.trim())) },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Text(
            if (step == Step.APPS) stringResource(R.string.choose_app) else title,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 22.sp,
        )
        if (step == Step.TYPES) {
            LazyColumn {
                item {
                    Group {
                        Action.Type.entries.forEachIndexed { index, type ->
                            if (index > 0) RowDivider()
                            RadioRow(stringResource(typeLabel(type)), selected = current.type == type) {
                                when (type) {
                                    Action.Type.OPEN_APP -> step = Step.APPS
                                    Action.Type.SHELL -> step = Step.SHELL
                                    else -> onPick(Action(type))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val context = LocalContext.current
            val apps by produceState(emptyList<AppEntry>()) {
                value = withContext(Dispatchers.IO) { launchableApps(context) }
            }
            var query by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search)) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(Modifier.fillMaxHeight()) {
                items(apps.filter { it.label.contains(query.trim(), ignoreCase = true) }, key = { it.component }) { app ->
                    val icon = remember(app.component) { app.icon.toBitmap(96, 96).asImageBitmap() }
                    SettingRow(
                        app.label,
                        onClick = { onPick(Action(Action.Type.OPEN_APP, app.component)) },
                        leading = { Image(icon, null, Modifier.size(36.dp)) },
                    )
                }
            }
        }
    }
}
