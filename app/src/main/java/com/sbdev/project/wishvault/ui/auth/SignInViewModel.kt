package com.sbdev.project.wishvault.ui.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.GoogleIdTokenProvider
import com.sbdev.project.wishvault.domain.auth.GoogleIdTokenResult
import com.sbdev.project.wishvault.domain.auth.SignInResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SignInUiState(
    val isSigningIn: Boolean = false,
    val error: SignInError? = null,
)

enum class SignInError { NoGoogleAccount, Network, Generic }

/**
 * Google account picker, then Firebase sign-in. On success nothing is navigated here: the app
 * shows the dashboard as soon as [AuthRepository.currentUser] has a user.
 */
@HiltViewModel
class SignInViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val google: GoogleIdTokenProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(SignInUiState())
    val state: StateFlow<SignInUiState> = _state.asStateFlow()

    /** [activityContext] hosts the account picker; it is only used for the duration of the call. */
    fun onSignInWithGoogle(activityContext: Context) {
        if (_state.value.isSigningIn) return
        _state.update { SignInUiState(isSigningIn = true) }
        viewModelScope.launch {
            val error = when (val token = google.getIdToken(activityContext)) {
                is GoogleIdTokenResult.Success -> when (auth.signInWithGoogle(token.idToken)) {
                    SignInResult.Success -> null
                    SignInResult.NetworkError -> SignInError.Network
                    is SignInResult.Failed -> SignInError.Generic
                }
                GoogleIdTokenResult.Cancelled -> null
                GoogleIdTokenResult.NoAccount -> SignInError.NoGoogleAccount
                is GoogleIdTokenResult.Failed -> SignInError.Generic
            }
            // Reset even on success: this screen comes back after a sign-out.
            _state.update { SignInUiState(isSigningIn = false, error = error) }
        }
    }

    fun onErrorShown() = _state.update { it.copy(error = null) }
}
