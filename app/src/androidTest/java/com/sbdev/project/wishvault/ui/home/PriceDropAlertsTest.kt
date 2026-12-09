package com.sbdev.project.wishvault.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.ui.UiTestData.drop
import com.sbdev.project.wishvault.ui.UiTestData.str
import com.sbdev.project.wishvault.ui.theme.WishlistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Price Drop Alert Card at the top of Home: one card, a carousel, and dismissing. */
@RunWith(AndroidJUnit4::class)
class PriceDropAlertsTest {

    @get:Rule
    val compose = createComposeRule()

    private val headphones = drop(1, "Headphones", price = 800.0, previous = 1_000.0)
    private val lamp = drop(2, "Desk lamp", price = 450.0, previous = 500.0)
    private val shoes = drop(3, "Running shoes", price = 2_000.0, previous = 2_600.0)

    private val opened = mutableListOf<WishItem>()
    private val deals = mutableListOf<WishItem>()
    private val dismissed = mutableListOf<WishItem>()

    /** Shows [initial]; a dismissed card goes away, as when Home's list drops it. */
    private fun show(initial: List<WishItem>) {
        compose.setContent {
            WishlistTheme(darkTheme = false) {
                var drops by remember { mutableStateOf(initial) }
                PriceDropAlerts(
                    drops = drops,
                    onOpenItem = { opened += it },
                    onViewDeal = { deals += it },
                    onDismiss = { dismissed += it; drops = drops - it },
                )
            }
        }
    }

    @Test
    fun oneDropShowsItsNewAndOldPriceAndTheSaving() {
        show(listOf(headphones))

        compose.onNodeWithText(str(R.string.drop_alert_title)).assertIsDisplayed()
        compose.onNodeWithText("Headphones").assertIsDisplayed()
        compose.onNodeWithText(str(R.string.drop_alert_percent, 20)).assertIsDisplayed()
        compose.onNodeWithText(Money.format(800.0, "INR")).assertIsDisplayed()
        compose.onNodeWithContentDescription(str(R.string.drop_alert_was, Money.format(1_000.0, "INR"))).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.drop_alert_savings, Money.format(200.0, "INR"))).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.drop_alert_view_deal)).assertIsDisplayed()
        // A single card has no "1 of 1".
        compose.onAllNodesWithText(str(R.string.drop_alert_position, 1, 1)).assertCountEquals(0)
    }

    @Test
    fun anItemInAnotherCurrencyShowsItsOwn() {
        show(listOf(drop(4, "Kindle", price = 90.0, previous = 120.0, currency = "USD")))
        compose.onNodeWithText(Money.format(90.0, "USD")).assertIsDisplayed()
    }

    @Test
    fun severalDropsShowAsACarouselWithTheirPosition() {
        show(listOf(headphones, lamp, shoes))

        compose.onNodeWithText("Headphones").assertIsDisplayed()
        compose.onNodeWithText(str(R.string.drop_alert_position, 1, 3)).assertIsDisplayed()
    }

    @Test
    fun theButtonsOpenTheDealOrTheItem() {
        show(listOf(headphones))

        compose.onNodeWithText(str(R.string.drop_alert_view_deal)).performClick()
        compose.onNodeWithText("Headphones").performClick()

        assertEquals(listOf(headphones), deals)
        assertEquals(listOf(headphones), opened)
        assertEquals(emptyList<WishItem>(), dismissed)
    }

    @Test
    fun dismissingACardRemovesItAndTheRestStay() {
        show(listOf(headphones, lamp))

        compose.onAllNodesWithContentDescription(str(R.string.drop_alert_dismiss))[0].performClick()

        assertEquals(listOf(headphones), dismissed)
        compose.onAllNodesWithText("Headphones").assertCountEquals(0)
        compose.onNodeWithText("Desk lamp").assertIsDisplayed()
        // Now the only one: shown as a single card.
        compose.onAllNodesWithText(str(R.string.drop_alert_position, 1, 1)).assertCountEquals(0)
    }

    @Test
    fun dismissingTheLastCardLeavesNothing() {
        show(listOf(headphones))

        compose.onNodeWithContentDescription(str(R.string.drop_alert_dismiss)).performClick()

        compose.onAllNodesWithText(str(R.string.drop_alert_title)).assertCountEquals(0)
        compose.onAllNodesWithText("Headphones").assertCountEquals(0)
    }

    @Test
    fun noCardWithoutADrop() {
        // An item whose price didn't go down (e.g. a rise after the alert) has no card.
        show(listOf(headphones.copy(price = 1_100.0)))
        compose.onAllNodesWithText(str(R.string.drop_alert_title)).assertCountEquals(0)
    }
}
