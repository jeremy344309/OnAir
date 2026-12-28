package com.israeliradio.app

import com.israeliradio.app.data.Updates
import org.junit.Assert.assertEquals
import org.junit.Test

class Build281Test {
    /** Each kind of device updates itself with the file made for it. */
    @Test fun theRightFileForEachDevice() {
        assertEquals("OnAir.apk", Updates.apkName(listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("OnAir-32bit.apk", Updates.apkName(listOf("armeabi-v7a", "armeabi")))
        assertEquals("OnAir-emulator.apk", Updates.apkName(listOf("x86_64", "arm64-v8a", "x86")))
        assertEquals("OnAir.apk", Updates.apkName(emptyList()))
        assertEquals(119, Updates.versionCodeOf("2.8.1"))
    }
}
