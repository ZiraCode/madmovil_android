package com.ziracode.madmovil

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.action.ViewActions.typeText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.espresso.matcher.ViewMatchers.Visibility
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.fares.FaresActivity
import com.ziracode.madmovil.ui.line.LineActivity
import com.ziracode.madmovil.ui.map.MapSupport
import com.ziracode.madmovil.ui.settings.SettingsActivity
import com.ziracode.madmovil.ui.stop.StopActivity
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke tests: every main screen opens and its basic moves work, without
 * asserting on live data (they talk to the real API, a handful of requests
 * per run). Run on the emulator with animations off:
 * .\gradlew.bat connectedDebugAndroidTest. Never on a phone in use: the
 * tests start screens that save recents.
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun homeSwitchesBetweenItsTabs() {
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.headerBand)).check(matches(isDisplayed()))
            onView(withId(R.id.favoritesRefresh)).check(matches(isDisplayed()))

            // Near you never asks for the location on its own: the tab just opens.
            onView(withId(R.id.nav_nearby)).perform(click())
            onView(withId(R.id.nearbyRefresh)).check(matches(isDisplayed()))

            if (MapSupport.isAvailable(context)) {
                onView(withId(R.id.nav_map)).perform(click())
                onView(withId(R.id.mapPanel)).check(matches(isDisplayed()))
                onView(withId(R.id.headerBand)).check(matches(withEffectiveVisibility(Visibility.GONE)))
            }

            onView(withId(R.id.nav_favorites)).perform(click())
            onView(withId(R.id.headerBand)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun searchOpensFromHomeAndTakesText() {
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.searchBox)).perform(click())
            onView(withId(R.id.query)).perform(typeText("sol"), closeSoftKeyboard())
            onView(withId(R.id.results)).check(matches(isDisplayed()))
            pressBack()
        }
    }

    @Test
    fun stopScreenShowsItsNameAndTabs() {
        val intent = StopActivity.intent(context, StopRef.Emt("62"), "Smoke test stop")
        ActivityScenario.launch<StopActivity>(intent).use {
            // The name given here is replaced by the API's own once the board arrives.
            onView(withId(R.id.stopName)).check(matches(isDisplayed()))
            onView(withId(R.id.arrivalsPanel)).check(matches(isDisplayed()))

            onView(withText(R.string.tab_transfers)).perform(click())
            onView(withId(R.id.transfersPanel)).check(matches(isDisplayed()))

            onView(withText(R.string.tab_lines)).perform(click())
            onView(withId(R.id.linesPanel)).check(matches(isDisplayed()))

            onView(withText(R.string.tab_arrivals)).perform(click())
            onView(withId(R.id.arrivalsPanel)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun crtmStopScreenHasATimetable() {
        // An interurban bus stop (CRTM): a timetable tab besides the arrivals.
        val intent = StopActivity.intent(context, StopRef.Crtm("07301"), "Smoke test CRTM stop")
        ActivityScenario.launch<StopActivity>(intent).use {
            onView(withText(R.string.tab_timetable)).perform(click())
            onView(withId(R.id.schedulePanel)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun lineScreenShowsItsChip() {
        val intent = LineActivity.intent(context, Network.EMT, "27", null, "Smoke test line")
        ActivityScenario.launch<LineActivity>(intent).use {
            onView(withId(R.id.lineChip)).check(matches(withText("27")))
            onView(withId(R.id.lineName)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun settingsScrollToTheEnd() {
        ActivityScenario.launch<SettingsActivity>(SettingsActivity.intent(context)).use {
            onView(withId(R.id.themeGroup)).perform(scrollTo()).check(matches(isDisplayed()))
            onView(withId(R.id.versionText)).perform(scrollTo()).check(matches(isDisplayed()))
        }
    }

    @Test
    fun faresScreenOpens() {
        ActivityScenario.launch<FaresActivity>(FaresActivity.intent(context)).use {
            onView(withId(R.id.backButton)).check(matches(isDisplayed()))
        }
    }
}
