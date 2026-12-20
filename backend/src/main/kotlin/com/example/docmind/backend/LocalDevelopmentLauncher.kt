package com.example.docmind.backend

import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Properties
import java.util.concurrent.TimeUnit

object LocalDevelopmentLauncher {
    private const val PORT = 8080
    private const val BACKEND_MAIN = "com.example.docmind.backend.ApplicationKt"

    @JvmStatic
    fun main(arguments: Array<String>) {
        val root = File(System.getProperty("user.dir"))
        val stateDirectory = root.resolve("backend/build/local-run").apply { mkdirs() }
        val pidFile = stateDirectory.resolve("backend.pid")
        if (arguments.singleOrNull() == "stop") {
            stopBackend(pidFile)
            return
        }
        val configuredPort = BackendEnvironment.load(root)("PORT")?.toIntOrNull() ?: PORT
        check(configuredPort == PORT) {
            "DocMind Full uses port 8080. Set PORT=8080 in backend/.env or use the manual run configuration."
        }
        val adb = findAdb(root)
        val devices = runCommand(adb, "devices").lineSequence().mapNotNull { line ->
            val fields = line.trim().split(Regex("\\s+"))
            fields.firstOrNull()?.takeIf { fields.size == 2 && fields[1] == "device" }
        }.toList()
        check(devices.isNotEmpty()) { "Start an emulator or connect an authorized USB device, then run DocMind Full again." }
        if (!isHealthy()) {
            check(!isPortOccupied()) { "Port 8080 is occupied but /health is unavailable. Stop the conflicting service first." }
            val java = File(System.getProperty("java.home"), "bin/" + if (isWindows()) "java.exe" else "java")
            val logFile = stateDirectory.resolve("backend.log")
            val process = ProcessBuilder(java.absolutePath, "-cp", System.getProperty("java.class.path"), BACKEND_MAIN)
                .directory(root)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
                .redirectErrorStream(true)
                .start()
            val startedAt = process.info().startInstant().orElseThrow { IllegalStateException("Cannot identify backend start time.") }
            pidFile.writeText("${process.pid()}\n$startedAt")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (!isHealthy()) {
                check(process.isAlive) { "Backend exited. See backend/build/local-run/backend.log." }
                if (System.nanoTime() >= deadline) {
                    process.destroy()
                    error("Backend did not become ready. See backend/build/local-run/backend.log.")
                }
                Thread.sleep(250)
            }
            println("DocMind backend started. Log: ${logFile.absolutePath}")
        } else {
            println("DocMind backend is already running; reusing port 8080.")
        }
        devices.forEach { serial ->
            runCommand(adb, "-s", serial, "reverse", "tcp:$PORT", "tcp:$PORT")
            println("Connected $serial to backend on port $PORT.")
        }
    }

    private fun findAdb(root: File): String {
        val properties = Properties()
        root.resolve("local.properties").takeIf { it.isFile }?.inputStream()?.use { properties.load(it) }
        val sdk = properties.getProperty("sdk.dir")
            ?: System.getenv("ANDROID_HOME")
            ?: System.getenv("ANDROID_SDK_ROOT")
        val adb = sdk?.let { File(it, "platform-tools/" + if (isWindows()) "adb.exe" else "adb") }
        return adb?.takeIf { it.isFile }?.absolutePath ?: "adb"
    }

    private fun runCommand(vararg command: String): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            error("ADB timed out. Check the emulator/USB connection.")
        }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        check(process.exitValue() == 0) { "ADB failed: $output" }
        return output
    }

    private fun isHealthy(): Boolean = try {
        val connection = URI("http://127.0.0.1:$PORT/health").toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 500
            connection.readTimeout = 500
            connection.responseCode == 200 &&
                connection.inputStream.bufferedReader().use { it.readText() }.contains("\"status\":\"ok\"")
        } finally {
            connection.disconnect()
        }
    } catch (_: Exception) {
        false
    }

    private fun isPortOccupied(): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", PORT), 500) }
        true
    } catch (_: Exception) {
        false
    }

    private fun stopBackend(pidFile: File) {
        val identity = pidFile.takeIf { it.isFile }?.readLines().orEmpty()
        val pid = identity.firstOrNull()?.toLongOrNull()
        val process = pid?.let { ProcessHandle.of(it).orElse(null) }
        if (process == null || !process.isAlive) {
            pidFile.delete()
            println("No managed DocMind backend is running.")
            return
        }
        check(identity.size == 2 && process.info().startInstant().orElse(null)?.toString() == identity[1]) {
            "Saved PID belongs to another process; it will not be stopped."
        }
        check(process.destroy()) { "Could not stop the local backend." }
        process.onExit().get(10, TimeUnit.SECONDS)
        pidFile.delete()
        println("DocMind backend stopped.")
    }

    private fun isWindows(): Boolean = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
}
