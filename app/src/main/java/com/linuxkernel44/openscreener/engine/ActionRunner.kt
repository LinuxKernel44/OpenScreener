package com.linuxkernel44.openscreener.engine

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.VibrationEffect
import android.os.VibratorManager
import com.linuxkernel44.openscreener.core.Action
import com.linuxkernel44.openscreener.core.Parsers
import com.linuxkernel44.openscreener.core.Prefs
import com.linuxkernel44.openscreener.priv.PrivShell
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Executes gesture actions. [run] blocks and must be called off the main thread. */
class ActionRunner(private val context: Context, handler: Handler) {
    private val prefs = Prefs(context)
    val recorder = ScreenRecorder(context)

    private val cameras = context.getSystemService(CameraManager::class.java)
    private val torchId: String? = runCatching {
        cameras.cameraIdList.firstOrNull { id ->
            val characteristics = cameras.getCameraCharacteristics(id)
            characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                characteristics.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull()

    @Volatile private var torchOn = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) torchOn = enabled
        }
    }

    init {
        cameras.registerTorchCallback(torchCallback, handler)
    }

    fun close() = cameras.unregisterTorchCallback(torchCallback)

    fun vibrate(long: Boolean = false) {
        if (!prefs.haptic) return
        val effect = if (long) VibrationEffect.EFFECT_HEAVY_CLICK else VibrationEffect.EFFECT_CLICK
        context.getSystemService(VibratorManager::class.java).defaultVibrator
            .vibrate(VibrationEffect.createPredefined(effect))
    }

    /** Returns false when the action could not be carried out. */
    fun run(action: Action, shell: PrivShell): Boolean = when (action.type) {
        Action.Type.NONE -> true
        Action.Type.SCREENSHOT -> screenshot(shell)
        Action.Type.RECORD_PANEL -> recorder.openPanel(shell)
        Action.Type.RECORD_NOW -> recorder.startNow(shell)
        Action.Type.TORCH -> toggleTorch()
        Action.Type.OPEN_APP -> shell.run(
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                "-f 0x10200000 -n ${Parsers.shellQuote(action.argument)}",
        ).let { it.ok && "Error" !in it.output }
        Action.Type.SHELL -> shell.run(action.argument, SHELL_TIMEOUT_SECONDS).ok
    }

    private fun screenshot(shell: PrivShell): Boolean {
        if (!prefs.silentScreenshot) return shell.run("input keyevent 120").ok
        val stamp = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.US).format(Date())
        val directory = "/sdcard/Pictures/Screenshots"
        val file = "$directory/Screenshot_${stamp}_OpenScreener.png"
        return shell.run("mkdir -p $directory && screencap -p $file").ok
    }

    private fun toggleTorch(): Boolean {
        val id = torchId ?: return false
        return runCatching { cameras.setTorchMode(id, !torchOn) }.isSuccess
    }

    private companion object {
        const val SHELL_TIMEOUT_SECONDS = 60
    }
}
