package com.drivedeck.sources

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.drivedeck.state.ConnectivitySnapshot

/**
 * Monitors Bluetooth HFP/A2DP connection state for the top-bar "Phone paired" indicator.
 * Safe on devices/emulators without Bluetooth hardware or before BLUETOOTH_CONNECT is granted.
 */
class BluetoothSource(
    private val context: Context,
    private val onStateChanged: () -> Unit
) {
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private var isRegistered = false
    private var phoneConnected = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            refresh()
        }
    }

    fun start() {
        refresh()
        if (!isRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
            isRegistered = true
        }
    }

    fun stop() {
        if (isRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            isRegistered = false
        }
    }

    @SuppressLint("MissingPermission")
    fun refresh() {
        val next = checkPhoneConnected()
        if (next != phoneConnected) {
            phoneConnected = next
            onStateChanged()
        }
    }

    fun snapshot(): ConnectivitySnapshot = ConnectivitySnapshot(phonePaired = phoneConnected)

    @SuppressLint("MissingPermission")
    private fun checkPhoneConnected(): Boolean {
        if (!hasBluetoothPermission()) return false
        val adapter = runCatching { bluetoothManager?.adapter }.getOrNull() ?: return false
        if (!adapter.isEnabled) return false

        val headsetState = runCatching {
            adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
        }.getOrDefault(BluetoothProfile.STATE_DISCONNECTED)

        val a2dpState = runCatching {
            adapter.getProfileConnectionState(BluetoothProfile.A2DP)
        }.getOrDefault(BluetoothProfile.STATE_DISCONNECTED)

        if (headsetState == BluetoothProfile.STATE_CONNECTED ||
            a2dpState == BluetoothProfile.STATE_CONNECTED
        ) {
            return true
        }

        // Some car head-unit MCUs bridge HFP/A2DP outside Android profiles; treat bonded phone
        // presence as paired fallback only if Bluetooth is enabled and a device is actively connected.
        return false
    }

    private fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
