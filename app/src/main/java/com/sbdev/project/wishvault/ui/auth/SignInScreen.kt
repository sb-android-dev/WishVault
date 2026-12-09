package com.sbdev.project.wishvault.ui.auth

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.ui.theme.WishlistTheme

@Composable
fun SignInRoot(viewModel: SignInViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // The Activity: Credential Manager shows the account picker over it.
    val activityContext = LocalContext.current
    SignInScreen(
        state = state,
        onSignInWithGoogle = { viewModel.onSignInWithGoogle(activityContext) },
        onErrorShown = viewModel::onErrorShown,
    )
}

@Composable
fun SignInScreen(
    state: SignInUiState,
    onSignInWithGoogle: () -> Unit,
    onErrorShown: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val errorText = state.error?.let { stringResource(it.messageRes()) }
    LaunchedEffect(state.error) {
        if (errorText != null) {
            snackbarHostState.showSnackbar(errorText)
            onErrorShown()
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier.size(96.dp),
            )
            Spacer(Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.sign_in_title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.sign_in_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 420.dp),
            )
            Spacer(Modifier.weight(1f))
            GoogleSignInButton(
                isLoading = state.isSigningIn,
                onClick = onSignInWithGoogle,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.sign_in_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 420.dp),
            )
        }
    }
}

/**
 * Google's standard "Sign in with Google" button (branding guidelines: neutral surface, grey
 * outline, the multi-colour G, and this exact label), in its light or dark variant.
 */
@Composable
private fun GoogleSignInButton(
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val container = if (dark) Color(0xFF131314) else Color.White
    val content = if (dark) Color(0xFFE3E3E3) else Color(0xFF1F1F1F)
    val outline = if (dark) Color(0xFF8E918F) else Color(0xFF747775)

    OutlinedButton(
        onClick = { if (!isLoading) onClick() },
        modifier = modifier.heightIn(min = 52.dp),
        shape = CircleShape,
        border = BorderStroke(1.dp, outline),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = container, contentColor = content),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isLoading) {
                val progress = stringResource(R.string.sign_in_progress)
                CircularProgressIndicator(
                    // Labelled, so the button isn't announced as unlabelled while it waits.
                    modifier = Modifier.size(22.dp).semantics { contentDescription = progress },
                    strokeWidth = 2.dp,
                    color = content,
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_google_g),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.sign_in_with_google),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

private fun SignInError.messageRes(): Int = when (this) {
    SignInError.NoGoogleAccount -> R.string.sign_in_error_no_account
    SignInError.Network -> R.string.sign_in_error_network
    SignInError.Generic -> R.string.sign_in_error_generic
}

@Preview(name = "Light", showSystemUi = true)
@Composable
private fun SignInScreenPreview() {
    WishlistTheme(darkTheme = false) {
        SignInScreen(state = SignInUiState(), onSignInWithGoogle = {}, onErrorShown = {})
    }
}

@Preview(name = "Dark, signing in", showSystemUi = true)
@Composable
private fun SignInScreenSigningInPreview() {
    WishlistTheme(darkTheme = true) {
        SignInScreen(state = SignInUiState(isSigningIn = true), onSignInWithGoogle = {}, onErrorShown = {})
    }
}
