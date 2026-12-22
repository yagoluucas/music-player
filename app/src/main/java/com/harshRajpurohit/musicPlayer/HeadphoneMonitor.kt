package com.harshRajpurohit.musicPlayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/** Android reports all existing devices as additions on registration. */
internal class HeadphoneRoutes(initialIds: Collection<Int>) {
    private val connected = initialIds.toMutableSet()

    fun added(ids: Collection<Int>): Boolean = connected.addAll(ids)
    fun removed(ids: Collection<Int>): Boolean = connected.removeAll(ids.toSet())
}

internal fun isHeadphoneOutput(type: Int, isSink: Boolean): Boolean = isSink && when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_HEARING_AID,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_USB_HEADSET -> true
    else -> false
}

internal class HeadphoneMonitor(
    private val context: Context,
    private val audioManager: AudioManager,
    private val onChange: () -> Unit
) : AudioDeviceCallback() {

    private fun Array<out AudioDeviceInfo>.headphoneIds() =
        filter { isHeadphoneOutput(it.type, it.isSink) }.map { it.id }

    private val routes = HeadphoneRoutes(
        audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).headphoneIds()
    )

    // Pause before audio can move to the loudspeaker, even on devices that
    // don't report the removed headphones through AudioDeviceCallback.
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onChange()
        }
    }

    fun start() {
        audioManager.registerAudioDeviceCallback(this, Handler(Looper.getMainLooper()))
        ContextCompat.registerReceiver(
            context, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun stop() {
        audioManager.unregisterAudioDeviceCallback(this)
        context.unregisterReceiver(noisyReceiver)
    }

    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
        if (routes.added(addedDevices.headphoneIds())) onChange()
    }

    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
        if (routes.removed(removedDevices.headphoneIds())) onChange()
    }
}
