package com.sbdev.project.wishvault.ui.auth

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.ui.UiTestData.str
import com.sbdev.project.wishvault.ui.theme.WishlistTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** What a signed-out user sees instead of the app (and its Settings). */
@RunWith(AndroidJUnit4::class)
class SignInScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var signIns = 0
    private var errorsShown = 0

    private fun show(state: SignInUiState) {
        compose.setContent {
            WishlistTheme(darkTheme = false) {
                SignInScreen(state = state, onSignInWithGoogle = { signIns++ }, onErrorShown = { errorsShown++ })
            }
        }
    }

    @Test
    fun signedOutOffersGoogleSignIn() {
        show(SignInUiState())

        compose.onNodeWithText(str(R.string.sign_in_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.sign_in_with_google)).performClick()

        assertEquals(1, signIns)
    }

    @Test
    fun whileSigningInTheButtonDoesNothing() {
        show(SignInUiState(isSigningIn = true))

        compose.onAllNodesWithText(str(R.string.sign_in_with_google)).assertCountEquals(0)
        compose.onNodeWithContentDescription(str(R.string.sign_in_progress)).assertIsDisplayed().performClick()
        assertEquals(0, signIns)
    }

    @Test
    fun aFailedSignInSaysWhy() {
        show(SignInUiState(error = SignInError.Network))

        compose.onNodeWithText(str(R.string.sign_in_error_network)).assertIsDisplayed()
    }
}
