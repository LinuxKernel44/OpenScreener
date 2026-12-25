package com.linuxkernel44.openscreener.engine

import android.content.ComponentName
import android.content.Context
import com.linuxkernel44.openscreener.core.Parsers
import com.linuxkernel44.openscreener.priv.PrivShell

/**
 * Drives the OxygenOS screen recorder.
 *
 * As root we call its service directly. A plain adb shell is refused by OnePlus's
 * permissions, so it has to tap the Quick Settings tile like a finger would.
 */
class ScreenRecorder(private val context: Context) {

    /** True while the OxygenOS recorder is capturing the screen. */
    fun isRecording(shell: PrivShell): Boolean =
        shell.run("dumpsys media_projection", 5).output.contains("packageName: $PACKAGE")

    /** Shows the system's "Start recording?" panel. */
    fun openPanel(shell: PrivShell): Boolean =
        if (shell.uid == 0) {
            shell.run("am start -n $PACKAGE/.MainActivity").ok
        } else {
            tapTile(shell)
        }

    fun startNow(shell: PrivShell): Boolean {
        if (shell.uid == 0) {
            return shell.run(
                "am start-foreground-service -n $PACKAGE/.RecorderService " +
                    "--ez recorder_condition_checked true --ez recorder_auto_start true",
            ).ok
        }
        if (!tapTile(shell)) return false
        repeat(3) {
            Thread.sleep(400)
            val button = Parsers.nodeCentre(
                dump(shell),
                "package" to PACKAGE,
                "resource-id" to "android:id/button1",
            )
            if (button != null) return tap(shell, button)
        }
        // No confirmation panel: the tile may have started recording by itself.
        return isRecording(shell)
    }

    fun stop(shell: PrivShell): Boolean {
        if (shell.uid == 0) {
            return shell.run(
                "content call --uri content://$PACKAGE.CommandRecorderProvider --method stopScreenRecord",
            ).ok
        }
        val tapped = tapTile(shell)
        shell.run("cmd statusbar collapse")
        return tapped
    }

    private fun tapTile(shell: PrivShell): Boolean {
        val label = tileLabel() ?: return false
        shell.run("cmd statusbar expand-settings")
        Thread.sleep(700)
        val tile = Parsers.nodeCentre(dump(shell), "content-desc" to label, "clickable" to "true")
        if (tile == null) {
            shell.run("cmd statusbar collapse")
            return false
        }
        return tap(shell, tile)
    }

    private fun tap(shell: PrivShell, point: Pair<Int, Int>): Boolean =
        shell.run("input tap ${point.first} ${point.second}").ok

    private fun dump(shell: PrivShell): String {
        val file = "/data/local/tmp/openscreener_ui.xml"
        return shell.run("uiautomator dump $file >/dev/null 2>&1; cat $file; rm -f $file").output
    }

    private fun tileLabel(): String? = runCatching {
        val tile = ComponentName(PACKAGE, "$PACKAGE.floatwindow.services.QuickPanelService")
        context.packageManager.getServiceInfo(tile, 0).loadLabel(context.packageManager).toString()
    }.getOrNull()

    companion object {
        const val PACKAGE = "com.oplus.screenrecorder"
    }
}
