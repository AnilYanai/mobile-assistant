package com.lpecom.gemglasses.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Routes microphone capture and speaker playback. Supports toggling between
 * phone earpiece ("call speaker" mode, default when no Bluetooth headset is
 * paired) and loudspeaker mode during live sessions.
 */
@Singleton
class BluetoothAudioRouter @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var active = false

    private val _speakerOn = MutableStateFlow(false)
    val speakerOn: StateFlow<Boolean> = _speakerOn

    /** Points communication audio at loudspeaker, Bluetooth headset, or earpiece. */
    fun routeToGlasses() {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        active = true
        applyRoute(_speakerOn.value)
    }

    /** Switches between loudspeaker (`true`) and earpiece/headset (`false`). */
    fun setSpeakerphone(enabled: Boolean) {
        _speakerOn.value = enabled
        if (active) applyRoute(enabled)
    }

    private fun applyRoute(useSpeaker: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (useSpeaker) {
                val speaker = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (speaker != null && audioManager.setCommunicationDevice(speaker)) {
                    Log.i(TAG, "communication device set to loudspeaker")
                    return
                }
            } else {
                val bt = audioManager.availableCommunicationDevices.firstOrNull { it.isBluetooth() }
                if (bt != null && audioManager.setCommunicationDevice(bt)) {
                    Log.i(TAG, "communication device set to ${bt.productName}")
                    return
                }
                val earpiece = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (earpiece != null && audioManager.setCommunicationDevice(earpiece)) {
                    Log.i(TAG, "communication device set to earpiece")
                    return
                }
                audioManager.clearCommunicationDevice()
            }
        }
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = useSpeaker
        if (!useSpeaker && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            audioManager.startBluetoothSco()
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = true
        }
    }

    /** Restores normal audio routing. */
    fun restore() {
        if (!active) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn = false
            @Suppress("DEPRECATION")
            audioManager.stopBluetoothSco()
        }
        @Suppress("DEPRECATION")
        audioManager.isSpeakerphoneOn = false
        audioManager.mode = AudioManager.MODE_NORMAL
        active = false
    }

    private fun AudioDeviceInfo.isBluetooth() =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                type == AudioDeviceInfo.TYPE_BLE_HEADSET)

    private companion object {
        const val TAG = "BluetoothAudioRouter"
    }
}
