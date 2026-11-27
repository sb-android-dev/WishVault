package com.sbdev.project.wishvault.ui.auth

import android.content.Context
import android.content.ContextWrapper
import com.sbdev.project.wishvault.MainDispatcherRule
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.auth.GoogleIdTokenProvider
import com.sbdev.project.wishvault.domain.auth.GoogleIdTokenResult
import com.sbdev.project.wishvault.domain.auth.SignInResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SignInViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val activity: Context = ContextWrapper(null)

    private class FakeAuth(var result: SignInResult = SignInResult.Success) : AuthRepository {
        val tokens = mutableListOf<String>()
        override val currentUser: StateFlow<AuthUser?> = MutableStateFlow(null)
        override suspend fun signInWithGoogle(idToken: String): SignInResult {
            tokens += idToken
            return result
        }
        override suspend fun signOut() = Unit
    }

    private fun viewModel(auth: AuthRepository, google: GoogleIdTokenProvider) = SignInViewModel(auth, google)

    @Test
    fun `picked account signs in to Firebase with its token`() = runTest {
        val auth = FakeAuth()
        val vm = viewModel(auth) { GoogleIdTokenResult.Success("id-token-1") }

        vm.onSignInWithGoogle(activity)

        assertEquals(listOf("id-token-1"), auth.tokens)
        assertEquals(SignInUiState(isSigningIn = false, error = null), vm.state.value)
    }

    @Test
    fun `shows progress while signing in and ignores repeated taps`() = runTest {
        val token = CompletableDeferred<GoogleIdTokenResult>()
        var pickerOpened = 0
        val vm = viewModel(FakeAuth()) { pickerOpened++; token.await() }

        vm.onSignInWithGoogle(activity)
        assertTrue(vm.state.value.isSigningIn)
        vm.onSignInWithGoogle(activity)
        assertEquals(1, pickerOpened)

        token.complete(GoogleIdTokenResult.Success("t"))
        assertFalse(vm.state.value.isSigningIn)
    }

    @Test
    fun `closing the account picker is not an error`() = runTest {
        val auth = FakeAuth()
        val vm = viewModel(auth) { GoogleIdTokenResult.Cancelled }

        vm.onSignInWithGoogle(activity)

        assertEquals(SignInUiState(), vm.state.value)
        assertTrue(auth.tokens.isEmpty())
    }

    @Test
    fun `no Google account on the device`() = runTest {
        val vm = viewModel(FakeAuth()) { GoogleIdTokenResult.NoAccount }
        vm.onSignInWithGoogle(activity)
        assertEquals(SignInError.NoGoogleAccount, vm.state.value.error)
    }

    @Test
    fun `picker failure is a generic error`() = runTest {
        val vm = viewModel(FakeAuth()) { GoogleIdTokenResult.Failed("boom") }
        vm.onSignInWithGoogle(activity)
        assertEquals(SignInError.Generic, vm.state.value.error)
    }

    @Test
    fun `Firebase errors map to network or generic`() = runTest {
        val auth = FakeAuth(SignInResult.NetworkError)
        val vm = viewModel(auth) { GoogleIdTokenResult.Success("t") }

        vm.onSignInWithGoogle(activity)
        assertEquals(SignInError.Network, vm.state.value.error)

        auth.result = SignInResult.Failed("invalid credential")
        vm.onSignInWithGoogle(activity)
        assertEquals(SignInError.Generic, vm.state.value.error)
    }

    @Test
    fun `an error clears once shown, and a new attempt clears it too`() = runTest {
        var result: GoogleIdTokenResult = GoogleIdTokenResult.NoAccount
        val vm = viewModel(FakeAuth()) { result }

        vm.onSignInWithGoogle(activity)
        vm.onErrorShown()
        assertNull(vm.state.value.error)

        vm.onSignInWithGoogle(activity)
        result = GoogleIdTokenResult.Success("t")
        vm.onSignInWithGoogle(activity)
        assertNull(vm.state.value.error)
    }
}
