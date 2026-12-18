package com.vpnbridge.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Extracts and manages the official Xray-core desktop binary (`xray.exe` on Windows)
 * bundled under `resources/xray/win-x64/`.
 */
class XrayProcessRunner {

    private var process: Process? = null
    private var logJob: Job? = null
    private var scope: CoroutineScope? = null

    val isRunning: Boolean
        get() = process?.isAlive == true

    fun start(
        configJson: String,
        onLog: (level: String, message: String) -> Unit
    ): Result<Unit> = runCatching {
        stop()

        val workDir = prepareBinaryDir()
        val xrayBin = File(workDir, "xray.exe")
        require(xrayBin.exists()) {
            "Xray binary not found at ${xrayBin.absolutePath}"
        }

        val configFile = File(workDir, "config.json")
        configFile.writeText(configJson, Charsets.UTF_8)

        val pb = ProcessBuilder(xrayBin.absolutePath, "run", "-c", configFile.absolutePath)
            .directory(workDir)
            .redirectErrorStream(true)

        val proc = pb.start()
        process = proc

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope
        logJob = newScope.launch {
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isNotBlank()) {
                        onLog("INFO", "Xray: $line")
                    }
                }
            }
        }
        onLog("INFO", "Started desktop Xray-core from ${xrayBin.absolutePath}")
    }

    fun stop() {
        logJob?.cancel()
        logJob = null
        process?.let { proc ->
            runCatching { proc.destroy() }
            if (proc.isAlive) {
                runCatching { proc.destroyForcibly() }
            }
        }
        process = null
        scope?.cancel()
        scope = null
    }

    private fun prepareBinaryDir(): File {
        val dir = File(System.getProperty("user.home"), ".vpnbridge/xray-bin")
        dir.mkdirs()

        val resources = listOf("xray.exe", "geoip.dat", "geosite.dat")
        for (name in resources) {
            val outFile = File(dir, name)
            if (!outFile.exists() || outFile.length() == 0L) {
                val stream = javaClass.classLoader.getResourceAsStream("xray/win-x64/$name")
                if (stream != null) {
                    stream.use { input ->
                        outFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
            }
        }
        return dir
    }
}
