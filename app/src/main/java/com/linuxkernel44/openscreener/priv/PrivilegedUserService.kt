package com.linuxkernel44.openscreener.priv

import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process.myUid
import androidx.annotation.Keep
import com.linuxkernel44.openscreener.IPrivilegedService
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Runs inside Shizuku's process, with uid 2000 (adb) or 0 (root). */
@Keep
class PrivilegedUserService : IPrivilegedService.Stub() {
    private val streams = ConcurrentHashMap<IBinder, Process>()

    override fun uid(): Int = myUid()

    override fun run(command: String, timeoutSeconds: Int): String {
        val result = Processes.run("sh", command, timeoutSeconds)
        return "${result.exitCode}\n${result.output}"
    }

    override fun open(command: String, owner: IBinder): ParcelFileDescriptor {
        stop(owner)
        val process = Processes.start("sh", command)
        streams[owner] = process
        owner.linkToDeath({ stop(owner) }, 0)
        val (read, write) = ParcelFileDescriptor.createPipe()
        thread(isDaemon = true) {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                    val buffer = ByteArray(1024)
                    while (true) {
                        val count = process.inputStream.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        out.flush()
                    }
                }
            }
            stop(owner)
        }
        return read
    }

    override fun stop(owner: IBinder) {
        streams.remove(owner)?.let(Processes::stop)
    }

    override fun destroy() {
        streams.values.forEach(Processes::stop)
        exitProcess(0)
    }
}
