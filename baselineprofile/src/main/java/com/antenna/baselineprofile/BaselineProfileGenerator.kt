package com.antenna.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app's Baseline Profile: the code Android compiles ahead of time when the app is
 * installed or updated, rather than interpreting it, then compiling it as it runs, so the app
 * starts sooner and its lists scroll without stutters the first times. It's what people do
 * most: start the app, scroll For you, then each of the other tabs. See build.gradle.kts for
 * how to run it.
 *
 * Not a startup profile too (includeInStartupProfile): R8 lays the code out in two DEX files
 * for one, each with its own copy of the names they share, which made the APK 0.6 MB bigger,
 * past its budget (.github/scripts/apk-security.py), for a small gain.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE) {
        start()
        scrollThrough()
        listOf("Subscriptions", "Watch later", "History", "Analytics", "For you").forEach { tab ->
            // The tab in the dock: the lowest of the texts, as a screen can have a heading of the
            // same name (Analytics' Subscriptions card).
            device.findObjects(By.text(tab)).maxByOrNull { it.visibleBounds.top }?.click() ?: return@forEach
            device.waitForIdle()
            scrollThrough()
        }
    }

    /** From the home screen to the app's first screen, For you. */
    private fun MacrobenchmarkScope.start() {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.text("For you")), WAIT_MS)
    }

    /** Down the tab's list and back up. */
    private fun MacrobenchmarkScope.scrollThrough() {
        val list = device.wait(Until.findObject(By.scrollable(true)), WAIT_MS) ?: return
        // Not from the edges, where the bars are.
        list.setGestureMarginPercentage(0.2f)
        // Swipes, not fling(), which waits for scroll events that Compose's lists don't send.
        repeat(2) {
            list.swipe(Direction.UP, 1f)
            device.waitForIdle()
        }
        list.swipe(Direction.DOWN, 1f)
        device.waitForIdle()
    }

    private companion object {
        /** The app's id (applicationId in app/build.gradle.kts). */
        const val PACKAGE = "com.example.antenna"
        const val WAIT_MS = 10_000L
    }
}
