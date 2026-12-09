package com.sbdev.project.wishvault.ui.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.model.Wishlist
import com.sbdev.project.wishvault.ui.UiTestData.drop
import com.sbdev.project.wishvault.ui.UiTestData.item
import com.sbdev.project.wishvault.ui.UiTestData.str
import com.sbdev.project.wishvault.ui.theme.WishlistTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Home with and without price-drop alerts, and the empty vault. */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val list = Wishlist(id = Wishlist.DEFAULT_ID, name = "My Wishlist")

    private fun show(state: HomeUiState) {
        compose.setContent {
            WishlistTheme(darkTheme = false) {
                HomeScreen(
                    state = state,
                    snackbarHostState = SnackbarHostState(),
                    onSearchChange = {},
                    onToggleCategory = {},
                    onToggleStore = {},
                    onToggleLayout = {},
                    onClearFilters = {},
                    onStatusChange = {},
                    onSortChange = {},
                    onSelectList = {},
                    onDelete = {},
                    onTogglePurchased = {},
                    onShareList = {},
                    onViewDeal = {},
                    onDismissDropAlert = {},
                    onAddItem = {},
                    onOpenItem = {},
                    onOpenCategories = {},
                    onOpenLists = {},
                    onOpenStats = {},
                    onOpenSettings = {},
                )
            }
        }
    }

    @Test
    fun anEmptyVaultSaysSoAndHasNoAlert() {
        show(HomeUiState(isLoading = false, list = list))

        compose.onNodeWithText(str(R.string.empty_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.empty_message)).assertIsDisplayed()
        compose.onAllNodesWithText(str(R.string.drop_alert_title)).assertCountEquals(0)
    }

    @Test
    fun whileLoadingTheEmptyMessageIsNotShown() {
        show(HomeUiState(isLoading = true, list = list))
        compose.onAllNodesWithText(str(R.string.empty_title)).assertCountEquals(0)
    }

    @Test
    fun aDropIsAlertedAboveTheList() {
        val headphones = drop(1, "Headphones", price = 800.0, previous = 1_000.0)
        val lamp = item(2, "Desk lamp")
        show(
            HomeUiState(
                isLoading = false,
                list = list,
                items = listOf(headphones, lamp),
                listHasItems = true,
                pendingCount = 2,
                pendingTotal = Totals.of(listOf(headphones, lamp)),
                priceDrops = listOf(headphones),
            )
        )

        compose.onNodeWithText(str(R.string.drop_alert_title)).assertIsDisplayed()
        compose.onNodeWithText("Desk lamp").assertIsDisplayed()
        // Headphones: once in the alert, once in the list.
        compose.onAllNodesWithText("Headphones").assertCountEquals(2)
        compose.onAllNodesWithText(str(R.string.empty_title)).assertCountEquals(0)
    }

    @Test
    fun aDismissedDropIsListedWithoutAnAlert() {
        // Home leaves dismissed drops out of priceDrops (WishItem.hasActiveDropAlert).
        val headphones = drop(1, "Headphones", price = 800.0, previous = 1_000.0).copy(isAlertDismissed = true)
        show(
            HomeUiState(
                isLoading = false,
                list = list,
                items = listOf(headphones),
                listHasItems = true,
                pendingCount = 1,
                pendingTotal = Totals.of(listOf(headphones)),
                priceDrops = listOf(headphones).filter { it.hasActiveDropAlert },
            )
        )

        compose.onAllNodesWithText(str(R.string.drop_alert_title)).assertCountEquals(0)
        compose.onNodeWithText("Headphones").assertIsDisplayed()
    }
}
