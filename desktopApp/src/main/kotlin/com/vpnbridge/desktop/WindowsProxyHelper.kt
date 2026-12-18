package com.vpnbridge.desktop

/**
 * Configures and cleans up Windows per-user system HTTP proxy settings via Registry (`reg.exe`)
 * and immediately notifies WinINet (`InternetSetOption`) so Chrome, Edge, and Windows apps
 * apply the proxy change right away without restarting.
 */
object WindowsProxyHelper {

    private const val REG_PATH =
        """HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"""

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)

    fun enableSystemProxy(host: String, httpPort: Int): Result<Unit> = runCatching {
        if (!isWindows()) return@runCatching
        val proxyServer = "$host:$httpPort"
        runReg("add", REG_PATH, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f")
        runReg("add", REG_PATH, "/v", "ProxyServer", "/t", "REG_SZ", "/d", proxyServer, "/f")
        runReg(
            "add", REG_PATH, "/v", "ProxyOverride", "/t", "REG_SZ",
            "/d", "localhost;127.*;10.*;172.16.*;192.168.*;<local>", "/f"
        )
        notifyWinInetRefresh()
    }

    fun disableSystemProxy(): Result<Unit> = runCatching {
        if (!isWindows()) return@runCatching
        runReg("add", REG_PATH, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "0", "/f")
        notifyWinInetRefresh()
    }

    private fun runReg(vararg args: String) {
        val exitCode = ProcessBuilder(listOf("reg") + args)
            .redirectErrorStream(true)
            .start()
            .waitFor()
        if (exitCode != 0) {
            error("reg ${args.firstOrNull()} exited with code $exitCode")
        }
    }

    private fun notifyWinInetRefresh() {
        val script = """
            Add-Type -TypeDefinition @"
            using System;
            using System.Runtime.InteropServices;
            public class WinInet {
                [DllImport("wininet.dll", SetLastError = true)]
                public static extern bool InternetSetOption(IntPtr hInternet, int dwOption, IntPtr lpBuffer, int dwBufferLength);
            }
"@
            [WinInet]::InternetSetOption([IntPtr]::Zero, 39, [IntPtr]::Zero, 0) | Out-Null
            [WinInet]::InternetSetOption([IntPtr]::Zero, 37, [IntPtr]::Zero, 0) | Out-Null
        """.trimIndent()

        runCatching {
            ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                .redirectErrorStream(true)
                .start()
                .waitFor()
        }
    }
}
