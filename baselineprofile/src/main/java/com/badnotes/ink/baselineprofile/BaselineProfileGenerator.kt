package com.badnotes.ink.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the classes/methods used on the hot paths (startup, opening a notebook, writing,
 * zooming) so they are AOT-compiled at install time instead of JIT-ed while the user writes.
 * Run with: ./gradlew :app:generateReleaseBaselineProfile (CI workflow "Baseline profile").
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()

        // Open (or create) a notebook.
        device.wait(Until.hasObject(By.text("New notebook")), 5_000)
        device.findObject(By.text("New notebook"))?.click()
        device.waitForIdle()
        Thread.sleep(1_500)

        val w = device.displayWidth
        val h = device.displayHeight
        // Handwriting-like strokes (finger input draws until a stylus is seen).
        repeat(6) { row ->
            val y = h / 4 + row * h / 14
            device.swipe(w / 6, y, w * 5 / 6, y + 20, 40)
            device.swipe(w / 5, y + 30, w / 2, y - 10, 25)
        }
        // Double-tap zoom in and out, then a fling.
        device.click(w / 2, h / 2); device.click(w / 2, h / 2)
        Thread.sleep(600)
        device.click(w / 2, h / 2); device.click(w / 2, h / 2)
        Thread.sleep(600)
        device.pressBack()
    }

    companion object {
        const val PACKAGE = "com.badnotes.app" // the applicationId (the code stays in com.badnotes.ink)
    }
}
