package com.linuxkernel44.openscreener.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import com.linuxkernel44.openscreener.R
import com.linuxkernel44.openscreener.core.Action
import com.linuxkernel44.openscreener.core.Backend
import com.linuxkernel44.openscreener.core.Gesture
import com.linuxkernel44.openscreener.core.GestureDetector
import com.linuxkernel44.openscreener.core.KeyEdge
import com.linuxkernel44.openscreener.core.Parsers
import com.linuxkernel44.openscreener.core.Prefs
import com.linuxkernel44.openscreener.core.Scheduler
import com.linuxkernel44.openscreener.priv.PrivShell
import com.linuxkernel44.openscreener.priv.RootShell
import com.linuxkernel44.openscreener.priv.ShizukuShell
import com.linuxkernel44.openscreener.ui.MainActivity
import rikka.shizuku.Shizuku
import java.io.Closeable
import java.util.concurrent.Executors

/**
 * Foreground service that listens to the Snap Key and runs the gesture actions.
 *
 * All of its state lives on one handler thread; actions run on a second thread so that a
 * slow one never delays the key.
 */
class KeyService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private lateinit var prefs: Prefs
    private lateinit var runner: ActionRunner
    private lateinit var detector: GestureDetector
    private lateinit var wakeLock: PowerManager.WakeLock
    private val actions = Executors.newSingleThreadExecutor()

    private var shell: PrivShell? = null
    private var stream: Closeable? = null
    /** Changes with each connection, so that a late "stream ended" of an old one is ignored. */
    private var generation = 0
    private var retryDelayMs = RETRY_MIN_MS
    /** Set when a press was used up (screen off, or it stopped a recording). */
    private var swallowRelease = false

    private val scheduler = Scheduler { delayMs, task ->
        val runnable = Runnable { task() }
        handler.postDelayed(runnable, delayMs)
        val cancel: () -> Unit = { handler.removeCallbacks(runnable) }
        cancel
    }

    private val reconnect = Runnable { connect() }

    private val shizukuReceived = Shizuku.OnBinderReceivedListener { handler.post { reconnectIfBetter() } }
    private val shizukuDead = Shizuku.OnBinderDeadListener {
        handler.post { if (shell?.backend == Backend.SHIZUKU) connect() }
    }
    private val shizukuPermission = Shizuku.OnRequestPermissionResultListener { _, _ ->
        handler.post { reconnectIfBetter() }
    }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = reconnectIfBetter()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("snap-key").apply { start() }
        handler = Handler(thread.looper)
        prefs = Prefs(this)
        runner = ActionRunner(this, handler)
        detector = GestureDetector(scheduler, prefs::gestureConfig, ::onGesture)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenScreener:gesture")
        wakeLock.setReferenceCounted(false)
        createChannel()
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON), null, handler)
        Shizuku.addBinderReceivedListener(shizukuReceived)
        Shizuku.addBinderDeadListener(shizukuDead)
        Shizuku.addRequestPermissionResultListener(shizukuPermission)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(EngineState.status.value),
            if (android.os.Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        if (!prefs.enabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Also the way the app says "a setting changed": only reconnect if it matters.
        handler.post { reconnectIfBetter() }
        return START_STICKY
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(shizukuReceived)
        Shizuku.removeBinderDeadListener(shizukuDead)
        Shizuku.removeRequestPermissionResultListener(shizukuPermission)
        unregisterReceiver(screenOn)
        handler.post {
            disconnect()
            runner.close()
            actions.shutdown()
            thread.quitSafely()
        }
        EngineState.status.value = Status.Off
        super.onDestroy()
    }

    // --- Connection -------------------------------------------------------------------------

    private fun reconnectIfBetter() {
        val current = shell
        if (current == null || stream == null || current.backend != prefs.backend) connect()
    }

    private fun disconnect() {
        generation++
        runCatching { stream?.close() }
        runCatching { shell?.close() }
        stream = null
        shell = null
        detector.reset()
    }

    private fun connect() {
        handler.removeCallbacks(reconnect)
        val preferred = prefs.backend
        val other = if (preferred == Backend.ROOT) Backend.SHIZUKU else Backend.ROOT
        // Already on the fallback: probe the preferred backend without dropping it.
        val current = shell
        if (current != null && stream != null && current.backend == other) {
            val better = open(preferred) ?: return
            disconnect()
            listen(better, fallback = false)
            return
        }
        disconnect()
        publish(Status.Connecting)
        val found = open(preferred) ?: open(other)
        if (found == null) {
            publish(Status.NoBackend)
            retryLater()
            return
        }
        listen(found, fallback = found.backend != preferred)
    }

    private fun open(backend: Backend): PrivShell? = when (backend) {
        Backend.ROOT -> RootShell.connect()
        Backend.SHIZUKU -> ShizukuShell.connect(this)
    }

    private fun listen(found: PrivShell, fallback: Boolean) {
        shell = found
        val device = Parsers.snapKeyDevice(found.run("getevent -pl").output)
        if (device == null) {
            publish(Status.NoKey)
            retryLater()
            return
        }
        keepAlive(found)
        val own = ++generation
        stream = runCatching {
            found.stream(
                "getevent $device",
                onLine = { line -> Parsers.keyEdge(line)?.let { edge -> handler.post { onKey(edge, own) } } },
                onEnd = { handler.post { onStreamEnd(own) } },
            )
        }.getOrElse {
            Log.w(TAG, "Cannot listen to $device", it)
            publish(Status.NoBackend)
            retryLater()
            return
        }
        publish(Status.Listening(found.backend, found.uid == 0, fallback))
    }

    private fun onStreamEnd(of: Int) {
        if (of != generation) return
        Log.w(TAG, "Key stream ended")
        disconnect()
        publish(Status.Connecting)
        retryLater()
    }

    private fun retryLater() {
        handler.removeCallbacks(reconnect)
        handler.postDelayed(reconnect, retryDelayMs)
        retryDelayMs = (retryDelayMs * 2).coerceAtMost(RETRY_MAX_MS)
    }

    /** OxygenOS freezes and kills background apps readily: ask it not to. */
    private fun keepAlive(shell: PrivShell) {
        shell.run(
            "cmd deviceidle whitelist +$packageName; " +
                "cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow; " +
                "pm grant $packageName android.permission.POST_NOTIFICATIONS",
        )
    }

    // --- Key events -------------------------------------------------------------------------

    private fun onKey(edge: KeyEdge, of: Int) {
        if (of != generation) return
        retryDelayMs = RETRY_MIN_MS
        val active = shell ?: return
        if (edge == KeyEdge.UP) {
            if (swallowRelease) swallowRelease = false else detector.onUp()
            return
        }
        swallowRelease = false
        if (!getSystemService(PowerManager::class.java).isInteractive) {
            swallowRelease = true
            return
        }
        wakeLock.acquire(WAKE_LOCK_MS)
        // While recording, any press stops it. Only asked at the start of a gesture.
        if (!detector.busy && runner.recorder.isRecording(active)) {
            swallowRelease = true
            runner.vibrate(long = true)
            actions.execute {
                if (!runner.recorder.stop(active)) Log.w(TAG, "Could not stop the recording")
            }
            return
        }
        detector.onDown()
    }

    private fun onGesture(gesture: Gesture) {
        val active = shell ?: return
        val action = prefs.action(gesture)
        if (action.type == Action.Type.NONE) return
        val started = SystemClock.elapsedRealtime()
        runner.vibrate(long = gesture == Gesture.LONG)
        actions.execute {
            val ok = runCatching { runner.run(action, active) }.getOrDefault(false)
            Log.i(TAG, "$gesture -> ${action.type}: ok=$ok in ${SystemClock.elapsedRealtime() - started} ms")
            EngineState.lastPress.value = LastPress(gesture, System.currentTimeMillis(), failed = !ok)
        }
    }

    // --- Notification -----------------------------------------------------------------------

    private fun publish(status: Status) {
        Log.i(TAG, "Status: $status")
        EngineState.status.value = status
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(status))
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(status: Status): Notification = Notification.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(statusTitle(status)))
        .setContentText(statusDetail(this, status))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    companion object {
        private const val TAG = "OpenScreener"
        private const val CHANNEL_ID = "listener"
        private const val NOTIFICATION_ID = 1
        private const val RETRY_MIN_MS = 2_000L
        private const val RETRY_MAX_MS = 60_000L
        private const val WAKE_LOCK_MS = 3_000L

        /** Starts the service, or tells it that settings changed. Stops it when disabled. */
        fun sync(context: Context) {
            val intent = Intent(context, KeyService::class.java)
            if (Prefs(context).enabled) {
                context.startForegroundService(intent)
            } else {
                context.stopService(intent)
            }
        }

        fun statusTitle(status: Status): Int = when (status) {
            Status.Off -> R.string.status_off
            Status.Connecting -> R.string.status_connecting
            is Status.Listening -> R.string.status_listening
            Status.NoBackend -> R.string.status_no_backend
            Status.NoKey -> R.string.status_no_key
        }

        fun statusDetail(context: Context, status: Status): String = when (status) {
            Status.Off -> context.getString(R.string.detail_off)
            Status.Connecting -> context.getString(R.string.detail_connecting)
            is Status.Listening -> {
                val name = when {
                    status.backend == Backend.ROOT -> context.getString(R.string.backend_root)
                    status.root -> context.getString(R.string.backend_shizuku_root)
                    else -> context.getString(R.string.backend_shizuku_adb)
                }
                context.getString(if (status.fallback) R.string.detail_fallback else R.string.detail_via, name)
            }
            Status.NoBackend -> context.getString(R.string.detail_no_backend)
            Status.NoKey -> context.getString(R.string.detail_no_key)
        }
    }
}
