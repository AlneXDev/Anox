package dev.anox.remote.net

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

data class BluetoothHostDevice(
    val name: String,
    val address: String,
)

/**
 * Lists paired Windows PCs for offline Bluetooth RFCOMM connection fallback when Wi-Fi
 * is unavailable or untrusted.
 */
object BluetoothHosts {
    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isEnabled(context: Context): Boolean {
        val mgr = context.getSystemService(BluetoothManager::class.java)
        return mgr?.adapter?.isEnabled == true
    }

    @SuppressLint("MissingPermission")
    fun bondedDevices(context: Context): List<BluetoothHostDevice> {
        if (!hasPermission(context)) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return runCatching {
            adapter.bondedDevices
                .orEmpty()
                .map { dev ->
                    BluetoothHostDevice(
                        name = dev.name?.takeIf { it.isNotBlank() } ?: dev.address,
                        address = dev.address,
                    )
                }
                .sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }
}
