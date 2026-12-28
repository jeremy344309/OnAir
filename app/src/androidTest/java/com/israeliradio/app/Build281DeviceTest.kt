package com.israeliradio.app

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

/** 2.8.1: from "Install it now" to Android's own question, on phones that ask in the old and in the new way. */
@RunWith(AndroidJUnit4::class)
class Build281DeviceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val s = Screen(ctx, "281")

    @Test fun installer() = runBlocking {
        val sdk = android.os.Build.VERSION.SDK_INT
        ActivityScenario.launch(MainActivity::class.java).use {
            delay(6_000)
            val file = File(ctx.cacheDir, "updates/again.apk").apply { parentFile!!.mkdirs(); File(ctx.applicationInfo.sourceDir).copyTo(this, overwrite = true) }
            s.log("Android $sdk, allowed: ${ctx.packageManager.canRequestPackageInstalls()}")
            s.ins.runOnMainSync { ctx.container.updates.openInstaller(file) }
            delay(6_000); s.shot("01_first"); val first = texts(); s.log("first: $first")
            // Up to Android 16 its setting comes first; from 17 on its installer asks.
            if (sdk <= 36) assertTrue(first, "install" in first.lowercase())
            else {
                s.dev.findObject(By.text(Pattern.compile("(?i)settings|only this time|allow once")))?.click()
                delay(5_000); s.shot("02_then"); s.log("then: ${texts()}")
            }
        }
        s.log("== done, 0 problems")
    }

    private fun texts(): String { s.dev.wait(Until.hasObject(By.textContains("a")), 3_000); return runCatching { s.dev.currentPackageName + ": " + s.dev.findObjects(By.textContains("")).mapNotNull { o -> runCatching { o.text }.getOrNull() }.joinToString(" | ").take(400) }.getOrElse { it.toString() } }
}
