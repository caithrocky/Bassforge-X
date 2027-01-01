package com.example

import android.media.AudioManager
import com.example.audio.AudioSplitPolicy
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.SpeakerProfile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSplitPolicyTest {

    private val speakerA = AudioDeviceSnapshot(
        deviceKey = "bt_AA:BB:CC:11:22:33",
        deviceName = "JBL Charge 5",
        deviceType = OutputDeviceType.BLUETOOTH_SPEAKER,
        isBluetooth = true,
        address = "AA:BB:CC:11:22:33"
    )

    private val speakerB = AudioDeviceSnapshot(
        deviceKey = "bt_DD:EE:FF:44:55:66",
        deviceName = "Sony XB100",
        deviceType = OutputDeviceType.BLUETOOTH_SPEAKER,
        isBluetooth = true,
        address = "DD:EE:FF:44:55:66"
    )

    private val phoneSpeaker = AudioDeviceSnapshot(
        deviceKey = "phone_speaker",
        deviceName = "Phone Speaker",
        deviceType = OutputDeviceType.PHONE_SPEAKER,
        isBluetooth = false
    )

    private val profileAEnabled = SpeakerProfile(
        deviceKey = speakerA.deviceKey,
        deviceName = speakerA.deviceName,
        deviceType = OutputDeviceType.BLUETOOTH_SPEAKER,
        audioSplitEnabled = true
    )

    private val profileBDisabled = SpeakerProfile(
        deviceKey = speakerB.deviceKey,
        deviceName = speakerB.deviceName,
        deviceType = OutputDeviceType.BLUETOOTH_SPEAKER,
        audioSplitEnabled = false
    )

    @Test
    fun `split strictly isolates enabled bluetooth speaker from other bluetooth devices`() {
        assertTrue(
            "Enabled Device A must activate split during call",
            AudioSplitPolicy.shouldActivateSplit(
                activeDevice = speakerA,
                profileForActiveDevice = profileAEnabled,
                isCallAudioActive = true
            )
        )
        assertFalse(
            "Disabled Device B must NOT activate split even when Device A has it enabled",
            AudioSplitPolicy.shouldActivateSplit(
                activeDevice = speakerB,
                profileForActiveDevice = profileBDisabled,
                isCallAudioActive = true
            )
        )
        assertFalse(
            "Mismatched profile A must NEVER enable split on Device B",
            AudioSplitPolicy.shouldActivateSplit(
                activeDevice = speakerB,
                profileForActiveDevice = profileAEnabled,
                isCallAudioActive = true
            )
        )
        assertFalse(
            "Missing profile must default to no split",
            AudioSplitPolicy.shouldActivateSplit(
                activeDevice = speakerB,
                profileForActiveDevice = null,
                isCallAudioActive = true
            )
        )
    }

    @Test
    fun `split never activates on non bluetooth outputs or outside calls`() {
        val phoneProfile = SpeakerProfile(
            deviceKey = phoneSpeaker.deviceKey,
            deviceName = phoneSpeaker.deviceName,
            deviceType = OutputDeviceType.PHONE_SPEAKER,
            audioSplitEnabled = true
        )
        assertFalse(
            AudioSplitPolicy.shouldActivateSplit(
                activeDevice = phoneSpeaker,
                profileForActiveDevice = phoneProfile,
                isCallAudioActive = true
            )
        )
        assertFalse(
            AudioSplitPolicy.isArmedForDevice(
                activeDevice = phoneSpeaker,
                profileForActiveDevice = phoneProfile
            )
        )
        assertFalse(
            AudioSplitPolicy.shouldActivateSplit(
                activeDevice = speakerA,
                profileForActiveDevice = profileAEnabled,
                isCallAudioActive = false
            )
        )
    }

    @Test
    fun `isCallMode detects ringtone telephony and voip communication only`() {
        assertTrue(AudioSplitPolicy.isCallMode(AudioManager.MODE_RINGTONE))
        assertTrue(AudioSplitPolicy.isCallMode(AudioManager.MODE_IN_CALL))
        assertTrue(AudioSplitPolicy.isCallMode(AudioManager.MODE_IN_COMMUNICATION))
        assertFalse(AudioSplitPolicy.isCallMode(AudioManager.MODE_NORMAL))
    }
}
