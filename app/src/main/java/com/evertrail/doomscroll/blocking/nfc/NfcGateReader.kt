package com.evertrail.doomscroll.blocking.nfc

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.core.content.ContextCompat

enum class NfcHardwareState {
    NO_HARDWARE,
    DISABLED,
    READY
}

sealed interface NfcGateEvent {
    data class StateChanged(val state: NfcHardwareState) : NfcGateEvent
    data object TagDiscovered : NfcGateEvent
}

/**
 * Mirrors de.c in the decompiled APK.
 * Uses NfcAdapter.enableReaderMode with flags 159 (NFC A|B|F|V|BARCODE|SKIP_NDEF_CHECK)
 * and 250ms presence check delay so tapping any physical NFC tag unlocks the gate.
 */
class NfcGateReader(
    private val activity: Activity,
    private val onEvent: (NfcGateEvent) -> Unit,
    private val simulateNoNfcHardware: Boolean = false
) {
    private var readerModeActive = false
    private var adapterStateReceiver: BroadcastReceiver? = null

    fun start() {
        registerAdapterReceiver()
        enableReaderIfAvailable()
    }

    fun stop() {
        unregisterAdapterReceiver()
        disableReaderMode()
    }

    fun enableReaderIfAvailable() {
        val hasNfcFeature = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC)
        if (!hasNfcFeature || simulateNoNfcHardware) {
            readerModeActive = false
            onEvent(NfcGateEvent.StateChanged(NfcHardwareState.NO_HARDWARE))
            return
        }

        val adapter = NfcAdapter.getDefaultAdapter(activity)
        if (adapter == null) {
            readerModeActive = false
            onEvent(NfcGateEvent.StateChanged(NfcHardwareState.NO_HARDWARE))
            return
        }

        if (!adapter.isEnabled) {
            readerModeActive = false
            onEvent(NfcGateEvent.StateChanged(NfcHardwareState.DISABLED))
            return
        }

        val extras = Bundle().apply {
            putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, PRESENCE_CHECK_DELAY_MS)
        }
        adapter.enableReaderMode(
            activity,
            { onEvent(NfcGateEvent.TagDiscovered) },
            READER_MODE_FLAGS,
            extras
        )
        readerModeActive = true
        onEvent(NfcGateEvent.StateChanged(NfcHardwareState.READY))
    }

    private fun disableReaderMode() {
        if (!readerModeActive) return
        runCatching {
            NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity)
        }
        readerModeActive = false
    }

    private fun registerAdapterReceiver() {
        if (adapterStateReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) {
                    enableReaderIfAvailable()
                }
            }
        }
        adapterStateReceiver = receiver
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun unregisterAdapterReceiver() {
        adapterStateReceiver?.let { runCatching { activity.unregisterReceiver(it) } }
        adapterStateReceiver = null
    }

    companion object {
        // Matches flags 159 in de.c: NFC_A(1) | NFC_B(2) | NFC_F(4) | NFC_V(8) | BARCODE(16) | SKIP_NDEF_CHECK(128)
        const val READER_MODE_FLAGS =
            NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_NFC_BARCODE or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        const val PRESENCE_CHECK_DELAY_MS = 250
    }
}
