package com.linuxkernel44.openscreener.priv

import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class ShellResult(val exitCode: Int, val output: String) {
    val ok: Boolean get() = exitCode == 0
}

/** Plain process helpers, shared by the `su` backend and the Shizuku user service. */
object Processes {
    /**
     * Runs [command] through [shell] (`sh` or `su`), feeding it on stdin, and returns the
     * merged output. The process is killed after [timeoutSeconds].
     */
    fun run(shell: String, command: String, timeoutSeconds: Int): ShellResult {
        val process = ProcessBuilder(shell).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = thread(isDaemon = true) {
            runCatching {
                process.inputStream.bufferedReader().forEachLine {
                    synchronized(output) { output.appendLine(it) }
                }
            }
        }
        // `exit` on its own line, so that a command cannot keep the shell waiting on stdin.
        process.outputStream.use { it.write("$command\nexit\n".toByteArray()) }
        val finished = process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        if (!finished) process.destroyForcibly()
        reader.join(1_000)
        return ShellResult(if (finished) process.exitValue() else -1, synchronized(output) { output.toString() })
    }

    /**
     * Starts a long-running [command]. It is killed when the returned process's stdin is
     * closed, which also happens if our own process dies.
     */
    fun start(shell: String, command: String): Process {
        val process = ProcessBuilder(shell).start()
        // One line: a shell reading its script from stdin would let `read` eat the next one.
        process.outputStream.write("$command & child=\$!; read _; kill \$child; exit\n".toByteArray())
        process.outputStream.flush()
        return process
    }

    fun stop(process: Process) {
        runCatching { process.outputStream.close() }
        if (!runCatching { process.waitFor(500, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
            process.destroy()
        }
    }
}
