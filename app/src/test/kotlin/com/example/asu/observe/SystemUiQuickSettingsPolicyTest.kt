package com.example.asu.observe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiQuickSettingsPolicyTest {
    @Test
    fun detectsExpandedQuickSettingsFromTheObservedSamsungShade() {
        val digest = ScreenDigest(
            "com.android.systemui",
            listOf(
                "[com.android.systemui] Display brightness",
                "[com.android.systemui] Brightness settings panel",
                "[com.android.systemui] Bluetooth,Off,Button",
                "[com.android.systemui] Wi-Fi,Off,Button",
                "[com.android.systemui] Mobile,data,On,Button",
                "[com.android.systemui] Location,Off,Button",
                "[com.android.systemui] Power off"
            )
        )
        assertTrue(SystemUiQuickSettingsPolicy.isExpandedQuickSettings(digest))
    }

    @Test
    fun genericNotificationShadeDoesNotTriggerRecovery() {
        val digest = ScreenDigest(
            "com.android.systemui",
            listOf("[com.android.systemui] Notifikasi", "[com.android.systemui] Messenger")
        )
        assertFalse(SystemUiQuickSettingsPolicy.isExpandedQuickSettings(digest))
    }

    @Test
    fun backgroundSystemUiLinesDoNotTriggerRecoveryForAnotherForegroundApp() {
        val digest = ScreenDigest(
            "com.facebook.orca",
            listOf(
                "[com.android.systemui] Display brightness",
                "[com.android.systemui] Bluetooth,Off,Button",
                "[com.android.systemui] Wi-Fi,Off,Button",
                "[com.android.systemui] Mobile,data,On,Button",
                "[com.facebook.orca] Chats"
            )
        )
        assertFalse(SystemUiQuickSettingsPolicy.isExpandedQuickSettings(digest))
    }

    @Test
    fun twoTilesAreInsufficientToDismissSystemUi() {
        val digest = ScreenDigest(
            "com.android.systemui",
            listOf(
                "Display brightness",
                "Bluetooth,Off,Button",
                "Wi-Fi,Off,Button"
            )
        )
        assertFalse(SystemUiQuickSettingsPolicy.isExpandedQuickSettings(digest))
    }
}
