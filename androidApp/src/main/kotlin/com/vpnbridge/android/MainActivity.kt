package com.vpnbridge.android

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.vpnbridge.shared.state.VpnBridgeController
import com.vpnbridge.shared.ui.VpnBridgeApp
import kotlinx.coroutines.CompletableDeferred

class MainActivity : ComponentActivity() {

    private var pendingVpnPermission: CompletableDeferred<Boolean>? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        pendingVpnPermission?.complete(result.resultCode == RESULT_OK)
        pendingVpnPermission = null
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val controller: VpnBridgeController by lazy {
        val bridge = AndroidPlatformBridge(
            appContext = applicationContext,
            requestVpnPermission = ::ensureVpnPermission
        )
        VpnBridgeController(bridge)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        setContent {
            VpnBridgeApp(controller)
        }
    }

    private suspend fun ensureVpnPermission(): Boolean {
        val intent = VpnService.prepare(this) ?: return true
        val deferred = CompletableDeferred<Boolean>()
        pendingVpnPermission = deferred
        vpnPermissionLauncher.launch(intent)
        return deferred.await()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
