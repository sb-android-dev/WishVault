package com.sbdev.project.wishvault.ui.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.model.AppSettings
import com.sbdev.project.wishvault.ui.UiTestData.plural
import com.sbdev.project.wishvault.ui.UiTestData.str
import com.sbdev.project.wishvault.ui.theme.WishlistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings signed in and signed out, Developer tools, and the sign-out steps. */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val asha = AuthUser("uid-1", "asha@example.com", "Asha Rao", null)
    private val calls = mutableListOf<String>()

    /** Shows Settings; [step] is the sign-out step, changed by the callbacks like the ViewModel would. */
    private fun show(
        account: AuthUser?,
        developer: Boolean = false,
        step: SignOutStep = SignOutStep.Idle,
        delete: DeleteAccountStep = DeleteAccountStep.Idle,
    ) {
        compose.setContent {
            WishlistTheme(darkTheme = false) {
                var signOutStep by remember { mutableStateOf(step) }
                var deleteStep by remember { mutableStateOf(delete) }
                SettingsScreen(
                    settings = AppSettings(),
                    account = account,
                    developer = developer,
                    signOutStep = signOutStep,
                    snackbarHostState = SnackbarHostState(),
                    onBack = { calls += "back" },
                    onRequestSignOut = { calls += "request"; signOutStep = SignOutStep.Confirm(localPhotos = 0) },
                    onConfirmSignOut = { calls += "confirm"; signOutStep = SignOutStep.Uploading },
                    onSignOutAnyway = { calls += "anyway" },
                    onCancelSignOut = { calls += "cancel"; signOutStep = SignOutStep.Idle },
                    onSetTheme = {},
                    onSetDynamicColor = {},
                    onSetCurrency = {},
                    onBackup = {},
                    onRestore = {},
                    onExportCsv = {},
                    onCheckPricesNow = { calls += "check" },
                    deleteAccountStep = deleteStep,
                    onRequestDeleteAccount = { calls += "delete?"; deleteStep = DeleteAccountStep.Confirm },
                    onConfirmDeleteAccount = { calls += "delete!"; deleteStep = DeleteAccountStep.Deleting },
                    onCancelDeleteAccount = { calls += "keep"; deleteStep = DeleteAccountStep.Idle },
                )
            }
        }
    }

    @Test
    fun signedInShowsTheAccountAndSignOut() {
        show(asha)

        compose.onNodeWithText(str(R.string.settings_account)).assertIsDisplayed()
        compose.onNodeWithText("Asha Rao").assertIsDisplayed()
        compose.onNodeWithText("asha@example.com").assertIsDisplayed()
        compose.onNodeWithText(str(R.string.action_sign_out)).assertIsDisplayed()
    }

    @Test
    fun anAccountWithoutANameShowsItsEmailOnce() {
        show(asha.copy(displayName = null))
        compose.onAllNodesWithText("asha@example.com").assertCountEquals(1)
    }

    @Test
    fun signedOutHasNoAccountSection() {
        show(account = null)

        compose.onAllNodesWithText(str(R.string.settings_account)).assertCountEquals(0)
        compose.onAllNodesWithText(str(R.string.action_sign_out)).assertCountEquals(0)
        compose.onAllNodesWithText(str(R.string.settings_delete_account)).assertCountEquals(0)
        compose.onNodeWithText(str(R.string.settings_theme)).assertIsDisplayed()
    }

    @Test
    fun developerToolsOnlyForDeveloperAccounts() {
        show(asha, developer = false)
        compose.onAllNodesWithText(str(R.string.debug_check_prices)).assertCountEquals(0)
    }

    @Test
    fun developerAccountsCanCheckPricesNow() {
        show(asha, developer = true)
        compose.onNodeWithText(str(R.string.debug_check_prices)).performScrollTo().performClick()
        assertEquals(listOf("check"), calls)
    }

    @Test
    fun deletingTheAccountAsksFirstAndCanBeCancelled() {
        show(asha)

        compose.onNodeWithText(str(R.string.settings_delete_account)).performClick()
        compose.onNodeWithText(str(R.string.delete_account_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.delete_account_message)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.action_cancel)).performClick()

        compose.onAllNodesWithText(str(R.string.delete_account_title)).assertCountEquals(0)
        assertEquals(listOf("delete?", "keep"), calls)
    }

    @Test
    fun confirmingTheDeletionWaitsForTheServerWithoutCancel() {
        show(asha)

        compose.onNodeWithText(str(R.string.settings_delete_account)).performClick()
        // The dialog's button (the row behind it has the same text).
        compose.onAllNodesWithText(str(R.string.action_delete_account))[1].performClick()

        compose.onNodeWithText(str(R.string.delete_account_progress_title)).assertIsDisplayed()
        compose.onAllNodesWithText(str(R.string.action_cancel)).assertCountEquals(0)
        assertEquals(listOf("delete?", "delete!"), calls)
    }

    @Test
    fun aDeletionThatFailedOfflineSaysSoAndCanBeTriedAgain() {
        show(asha, delete = DeleteAccountStep.Failed(offline = true))

        compose.onNodeWithText(str(R.string.delete_account_failed_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.delete_account_failed_offline)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.action_try_again)).performClick()
        assertEquals(listOf("delete!"), calls)
    }

    @Test
    fun aDeletionThatFailedOnTheServerSaysToTryLater() {
        show(asha, delete = DeleteAccountStep.Failed(offline = false))
        compose.onNodeWithText(str(R.string.delete_account_failed_message)).assertIsDisplayed()
    }

    @Test
    fun aboutLinksThePrivacyPolicy() {
        show(account = null)
        compose.onNodeWithText(str(R.string.settings_privacy_policy)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun signingOutAsksFirstAndCanBeCancelled() {
        show(asha)

        compose.onNodeWithText(str(R.string.action_sign_out)).performClick()
        compose.onNodeWithText(str(R.string.sign_out_confirm_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.action_cancel)).performClick()

        compose.onAllNodesWithText(str(R.string.sign_out_confirm_title)).assertCountEquals(0)
        assertEquals(listOf("request", "cancel"), calls)
    }

    @Test
    fun confirmingUploadsFirst() {
        show(asha)

        compose.onNodeWithText(str(R.string.action_sign_out)).performClick()
        // The dialog's button (the row behind it has the same text).
        compose.onAllNodesWithText(str(R.string.action_sign_out))[1].performClick()

        compose.onNodeWithText(str(R.string.sign_out_uploading_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.sign_out_uploading_message)).assertIsDisplayed()
        assertEquals(listOf("request", "confirm"), calls)
    }

    @Test
    fun theConfirmationWarnsAboutPhotosThatAreNotBackedUp() {
        show(asha, step = SignOutStep.Confirm(localPhotos = 2))
        compose.onNodeWithText(plural(R.plurals.sign_out_photos_warning, 2)).assertIsDisplayed()
    }

    @Test
    fun changesThatCouldNotBeUploadedNeedSigningOutAnyway() {
        show(asha, step = SignOutStep.Unsynced(changes = 3))

        compose.onNodeWithText(str(R.string.sign_out_unsynced_title)).assertIsDisplayed()
        compose.onNodeWithText(plural(R.plurals.sign_out_unsynced_message, 3)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.action_sign_out_anyway)).performClick()

        assertEquals(listOf("anyway"), calls)
    }
}
