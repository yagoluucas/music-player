package com.harshRajpurohit.musicPlayer

import android.media.AudioDeviceInfo
import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphoneMonitorTest {
    @Test
    fun onlyFocusLossRequiresAPause() {
        assertTrue(isAudioFocusLoss(AudioManager.AUDIOFOCUS_LOSS))
        assertTrue(isAudioFocusLoss(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        assertTrue(isAudioFocusLoss(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        assertFalse(isAudioFocusLoss(AudioManager.AUDIOFOCUS_GAIN))
        assertFalse(isAudioFocusLoss(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT))
    }

    @Test
    fun registeringWhileHeadphonesAreConnectedDoesNotPause() {
        val routes = HeadphoneRoutes(listOf(3, 7))
        assertFalse(routes.added(listOf(7, 3)))
        assertFalse(routes.added(listOf(3)))
    }

    @Test
    fun connectDisconnectAndReconnectTriggerOnePauseEach() {
        val routes = HeadphoneRoutes(emptyList())
        assertTrue(routes.added(listOf(3)))
        assertFalse(routes.added(listOf(3)))
        assertTrue(routes.removed(listOf(3)))
        assertFalse(routes.removed(listOf(3)))
        assertTrue(routes.added(listOf(3)))
    }

    @Test
    fun secondHeadsetIsDetectedEvenWhenOneIsAlreadyPresent() {
        val routes = HeadphoneRoutes(listOf(3))
        assertTrue(routes.added(listOf(3, 8)))
        assertTrue(routes.removed(listOf(8)))
        assertFalse(routes.added(listOf(3)))
    }

    @Test
    fun headsetOutputsCountButInputsAndUnrelatedOutputsDoNot() {
        listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET
        ).forEach { type ->
            assertTrue(isHeadphoneOutput(type, isSink = true))
            assertFalse(isHeadphoneOutput(type, isSink = false))
        }
        assertFalse(isHeadphoneOutput(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, isSink = true))
        assertFalse(isHeadphoneOutput(AudioDeviceInfo.TYPE_HDMI, isSink = true))
    }
}
