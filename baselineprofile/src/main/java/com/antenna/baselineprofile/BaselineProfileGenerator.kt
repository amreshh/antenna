package com.antenna.baselineprofile

import android.graphics.Rect
import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app's Baseline Profile: the code Android compiles ahead of time when the app is
 * installed or updated, rather than interpreting it, then compiling it as it runs, so the app
 * starts sooner, its lists scroll without stutters the first times, and videos open sooner.
 * It's what people do most: start the app, scroll For you, then each of the other tabs, then
 * watch a video ([watch]). See build.gradle.kts for how to run it.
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
        watch()
    }

    /** From the home screen to the app's first screen, For you. */
    private fun MacrobenchmarkScope.start() {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.text("For you")), WAIT_MS)
    }

    /**
     * Watching a video, opened from its link as from another app: it loads and plays, a double
     * tap skips ahead, a tap shows its controls, then the menu behind ⚙ and fullscreen. Then its
     * details and Up next scroll, Back shrinks it into the mini player, a tap brings it back, and
     * it's closed. A step whose button doesn't turn up (the video didn't load, say) is left out,
     * not failed: the profile is still made, without it.
     */
    private fun MacrobenchmarkScope.watch() {
        // Through the shell: startActivityAndWait fails when the activity is running already.
        device.executeShellCommand("am start -a android.intent.action.VIEW -d $VIDEO -n $PACKAGE/$ACTIVITY")
        if (!device.wait(Until.hasObject(title()), LOAD_MS)) return
        // Playing a while, until the controls it showed as it started have gone again.
        SystemClock.sleep(PLAY_MS)
        device.wait(Until.gone(controls()), WAIT_MS)
        val video = device.findObject(By.res(PACKAGE, "exo_content_frame"))?.visibleBounds ?: return
        // A double tap on its right half: 10 seconds ahead.
        repeat(2) {
            device.click(video.left + video.width() * 3 / 4, video.centerY())
            SystemClock.sleep(TAP_GAP_MS)
        }
        SystemClock.sleep(SETTLE_MS)
        // The menu behind ⚙, and its qualities; Back closes it.
        if (showControls(video)) {
            device.findObject(controls())?.click()
            if (device.wait(Until.hasObject(By.text(MENU)), WAIT_MS)) {
                device.findObject(By.text("Quality"))?.click()
                SystemClock.sleep(SETTLE_MS)
                device.pressBack()
            }
        }
        // Fullscreen, where the details go (on phones, sideways); Back leaves it.
        if (showControls(video)) {
            device.findObject(By.res(FULLSCREEN))?.click()
            if (device.wait(Until.gone(title()), WAIT_MS)) {
                SystemClock.sleep(SETTLE_MS)
                device.pressBack()
                device.wait(Until.hasObject(title()), WAIT_MS)
            }
        }
        // The details, with Up next under them; on big screens Up next is beside the video.
        listOf(title(), By.text("Up next"))
            .mapNotNull { device.findObject(By.scrollable(true).hasDescendant(it)) }
            .distinctBy { it.visibleBounds }
            .forEach { scrollThrough(it) }
        // Back shrinks it into the mini player, which a tap brings back; then shrunk, it's closed.
        device.pressBack()
        device.wait(Until.findObject(mini()), WAIT_MS)?.click() ?: return
        if (!device.wait(Until.hasObject(title()), WAIT_MS)) return
        device.pressBack()
        device.wait(Until.findObject(By.desc("Close the player")), WAIT_MS)?.click()
        device.wait(Until.gone(mini()), WAIT_MS)
    }

    /** The video's controls; hidden, a tap on the video (clear of their buttons) shows them. */
    private fun MacrobenchmarkScope.showControls(video: Rect): Boolean {
        if (!device.hasObject(controls())) device.click(video.left + video.width() / 8, video.centerY())
        return device.wait(Until.hasObject(controls()), WAIT_MS)
    }

    /** Down the tab's list and back up. */
    private fun MacrobenchmarkScope.scrollThrough() {
        device.wait(Until.findObject(By.scrollable(true)), WAIT_MS)?.let { scrollThrough(it) }
    }

    /** Down [list] and back up. */
    private fun MacrobenchmarkScope.scrollThrough(list: UiObject2) {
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
        /** The app's id (applicationId in app/build.gradle.kts), and the activity links open. */
        const val PACKAGE = "com.example.antenna"
        const val ACTIVITY = "com.antenna.ui.MainActivity"

        /** The smoke test's video (.github/scripts/smoke-test.sh): public, and up for 15+ years. */
        const val VIDEO = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"

        const val WAIT_MS = 10_000L

        /** How long a video's details may take to load. */
        const val LOAD_MS = 30_000L
        const val PLAY_MS = 5_000L

        /** For a change to be over: the skip, the menu's next page, turning sideways. */
        const val SETTLE_MS = 1_500L

        /** Between a double tap's taps: over the 40 ms it needs, under the 300 it may take. */
        const val TAP_GAP_MS = 100L

        /** The rows of the menu behind ⚙ (PlayerScreen.kt): one of them is there once it's open. */
        val MENU: Pattern = Pattern.compile("Quality|Playback speed")
        val FULLSCREEN: Pattern = Pattern.compile("$PACKAGE:id/exo_(minimal_)?fullscreen")

        // Made anew for each search, as a BySelector changes as it's built on.

        /** The video's title: there once its details have loaded (TAG_TITLE in PlayerScreen.kt). */
        fun title(): BySelector = By.res("player_title")

        /** ⚙ in the video's controls: there while they show. */
        fun controls(): BySelector = By.res(PACKAGE, "exo_settings")

        /** The mini player (TAG_MINI in PlayerScreen.kt). */
        fun mini(): BySelector = By.res("mini_player")
    }
}
