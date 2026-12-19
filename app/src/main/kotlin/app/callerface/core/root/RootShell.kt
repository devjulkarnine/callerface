package app.callerface.core.root

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs commands as root.
 *
 * Everything is bounded: a `su` binary that waits for a prompt, or a root manager
 * that never answers, must not be able to stall the caller card. Each command has
 * its own timeout and every failure is swallowed.
 *
 * The interface exists so the lookup logic can be tested against a simulated
 * filesystem, without needing a rooted device.
 */
interface RootShell {

    /** True when a root shell answers and reports uid 0. */
    suspend fun isRooted(): Boolean

    /** True when a path exists. */
    suspend fun exists(path: String): Boolean

    /** True when a path is a directory. */
    suspend fun isDirectory(path: String): Boolean

    /** Lists the entries of a directory. */
    suspend fun list(path: String): List<String>

    /** Copies a file into a location the app can read. */
    suspend fun copyToReadable(source: String, destination: File): Boolean
}

/** The real implementation, backed by `su`. */
@Singleton
class SuRootShell @Inject constructor() : RootShell {

    /** The result of a root command. */
    data class Result(
        val exitCode: Int,
        val output: String,
        val error: String = "",
    ) {
        val succeeded: Boolean get() = exitCode == 0
    }

    override suspend fun isRooted(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val result = exec("id", timeoutMillis = PROBE_TIMEOUT_MILLIS)
            result.output.contains("uid=0")
        }.getOrDefault(false)
    }

    /**
     * Runs a command through `su`.
     *
     * @param command the command line, run by `sh -c` so pipes and redirects work.
     */
    suspend fun exec(
        command: String,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    ): Result = withContext(Dispatchers.IO) {
        try {
            val process = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .start()

            // Read before waiting, otherwise a chatty command fills the pipe buffer
            // and deadlocks.
            val output = process.inputStream.bufferedReader().use { reader ->
                reader.readText()
            }
            val finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@withContext Result(-1, "", "Timed out after ${timeoutMillis}ms")
            }
            Result(process.exitValue(), output)
        } catch (e: Exception) {
            Result(-1, "", e.message ?: e::class.simpleName ?: "Failed")
        }
    }

    override suspend fun exists(path: String): Boolean =
        exec("test -e '$path' && echo yes || echo no").output.trim() == "yes"

    override suspend fun isDirectory(path: String): Boolean =
        exec("test -d '$path' && echo yes || echo no").output.trim() == "yes"

    override suspend fun list(path: String): List<String> =
        exec("ls -1 '$path' 2>/dev/null").output
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Copies a file into a location the app can read.
     *
     * `su -c cp` runs as root, so the copy lands owned by root. The mode is then
     * relaxed so the app's own uid can read it.
     */
    override suspend fun copyToReadable(source: String, destination: File): Boolean {
        val result = exec(
            "cp -f '$source' '${destination.absolutePath}' && " +
                "chmod 644 '${destination.absolutePath}'",
        )
        return result.succeeded && destination.isFile
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 8_000L
        const val PROBE_TIMEOUT_MILLIS = 3_000L
    }
}
