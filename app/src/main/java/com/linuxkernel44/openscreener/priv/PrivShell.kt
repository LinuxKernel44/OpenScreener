package com.linuxkernel44.openscreener.priv

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.linuxkernel44.openscreener.BuildConfig
import com.linuxkernel44.openscreener.IPrivilegedService
import com.linuxkernel44.openscreener.core.Backend
import rikka.shizuku.Shizuku
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A privileged shell, whichever way we got it. Every call blocks: never use the main thread. */
interface PrivShell : Closeable {
    val backend: Backend

    /** 0 when running as root, 2000 for a plain adb shell. */
    val uid: Int

    fun run(command: String, timeoutSeconds: Int = 15): ShellResult

    /** Starts [command] and reports its output line by line until closed. */
    fun stream(command: String, onLine: (String) -> Unit, onEnd: () -> Unit): Closeable
}

private fun readLines(input: java.io.InputStream, onLine: (String) -> Unit, onEnd: () -> Unit) {
    thread(isDaemon = true, name = "priv-stream") {
        runCatching { input.bufferedReader().forEachLine(onLine) }
        onEnd()
    }
}

class RootShell private constructor() : PrivShell {
    override val backend = Backend.ROOT
    override val uid = 0

    override fun run(command: String, timeoutSeconds: Int): ShellResult =
        runCatching { Processes.run("su", command, timeoutSeconds) }
            .getOrElse { ShellResult(-1, it.message.orEmpty()) }

    override fun stream(command: String, onLine: (String) -> Unit, onEnd: () -> Unit): Closeable {
        val process = Processes.start("su", command)
        readLines(process.inputStream, onLine, onEnd)
        return Closeable { Processes.stop(process) }
    }

    override fun close() = Unit

    companion object {
        /** Null when `su` is missing or refuses us (KernelSU hides it until the app is allowed). */
        fun connect(): RootShell? {
            val id = runCatching { Processes.run("su", "id -u", 20) }.getOrNull() ?: return null
            return if (id.ok && id.output.trim() == "0") RootShell() else null
        }
    }
}

class ShizukuShell private constructor(
    private val service: IPrivilegedService,
    private val args: Shizuku.UserServiceArgs,
    private val connection: ServiceConnection,
    override val uid: Int,
) : PrivShell {
    override val backend = Backend.SHIZUKU

    override fun run(command: String, timeoutSeconds: Int): ShellResult = runCatching {
        val reply = service.run(command, timeoutSeconds)
        ShellResult(reply.substringBefore('\n').toInt(), reply.substringAfter('\n'))
    }.getOrElse { ShellResult(-1, it.message.orEmpty()) }

    override fun stream(command: String, onLine: (String) -> Unit, onEnd: () -> Unit): Closeable {
        val owner = Binder()
        val pipe = service.open(command, owner)
        readLines(ParcelFileDescriptor.AutoCloseInputStream(pipe), onLine, onEnd)
        return Closeable { runCatching { service.stop(owner) } }
    }

    override fun close() {
        // Also ends our process inside Shizuku: nothing privileged should outlive its use.
        runCatching { Shizuku.unbindUserService(args, connection, true) }
    }

    companion object {
        fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

        fun hasPermission(): Boolean = isRunning() && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        fun connect(context: Context): ShizukuShell? {
            if (!hasPermission()) return null
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, PrivilegedUserService::class.java.name),
            )
                .daemon(false)
                .processNameSuffix("shell")
                .version(BuildConfig.VERSION_CODE)
            val bound = CountDownLatch(1)
            var service: IPrivilegedService? = null
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    if (binder != null && binder.pingBinder()) {
                        service = IPrivilegedService.Stub.asInterface(binder)
                    }
                    bound.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            }
            return runCatching {
                Shizuku.bindUserService(args, connection)
                bound.await(10, TimeUnit.SECONDS)
                service?.let { ShizukuShell(it, args, connection, it.uid()) }
            }.getOrNull()
        }
    }
}
