package com.sbdev.project.wishvault

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import com.sbdev.project.wishvault.ui.components.LocalCurrency
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import com.sbdev.project.wishvault.core.Links
import com.sbdev.project.wishvault.data.notifications.NotificationPromptController
import com.sbdev.project.wishvault.data.notifications.PromptReason
import com.sbdev.project.wishvault.ui.notifications.NotificationPromptHost
import kotlinx.coroutines.launch
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import com.sbdev.project.wishvault.domain.model.AppSettings
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.ui.auth.SignInRoot
import com.sbdev.project.wishvault.ui.navigation.AppNavHost
import com.sbdev.project.wishvault.ui.navigation.ExternalRequest
import com.sbdev.project.wishvault.ui.theme.WishlistTheme
import com.sbdev.project.wishvault.ui.theme.isAppInDarkTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { viewModel.settings.value == null }
        enableEdgeToEdge()

        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val request by viewModel.externalRequest.collectAsStateWithLifecycle()
            val signedIn = viewModel.currentUser.collectAsStateWithLifecycle().value != null
            val current = settings ?: return@setContent
            val darkTheme = isAppInDarkTheme(current.themeMode)

            // Bar icons follow the app's theme setting, not just the system's dark mode.
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(LightNavigationScrim, DarkNavigationScrim) { darkTheme },
                )
                onDispose {}
            }

            WishlistTheme(
                darkTheme = darkTheme,
                dynamicColor = current.dynamicColor,
            ) {
                CompositionLocalProvider(LocalCurrency provides current.currencyCode) {
                    // Signed out: only the sign-in screen. Signing in swaps in the app (so Back from
                    // the dashboard can't return here), and signing out swaps it back. Shares and
                    // notification taps that arrive while signed out wait until after sign-in.
                    AnimatedContent(targetState = signedIn, label = "auth") { isSignedIn ->
                        if (isSignedIn) {
                            AppNavHost(
                                externalRequest = request,
                                onExternalRequestHandled = viewModel::clearExternalRequest,
                            )
                            NotificationPromptHost(
                                reason = viewModel.notificationPrompt.collectAsStateWithLifecycle().value,
                                onNotNow = viewModel::notificationsNotNow,
                                onResult = viewModel::onNotificationPermissionResult,
                            )
                        } else {
                            SignInRoot()
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val request = when {
            intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                ExternalRequest.AddShared(
                    url = Links.extractUrl(text),
                    title = Links.extractTitle(text, subject),
                )
            }
            intent.action == ACTION_OPEN_ITEM -> intent.getLongExtra(EXTRA_ITEM_ID, -1)
                .takeIf { it > 0 }?.let { ExternalRequest.OpenItem(it) }
            intent.getBooleanExtra(EXTRA_ADD_ITEM, false) -> ExternalRequest.AddShared(null, null)
            else -> null
        }
        if (request != null) viewModel.setExternalRequest(request)
    }

    companion object {
        /** Scrims behind 3-button navigation (API < 29): brand surfaces at the platform's default alpha. */
        private val LightNavigationScrim = android.graphics.Color.argb(0xE6, 0xF3, 0xFC, 0xF5)
        private val DarkNavigationScrim = android.graphics.Color.argb(0x80, 0x0C, 0x15, 0x12)

        const val ACTION_OPEN_ITEM = "com.sbdev.project.wishvault.OPEN_ITEM"
        const val EXTRA_ITEM_ID = "item_id"
        const val EXTRA_ADD_ITEM = "add_item"
    }
}

@HiltViewModel
class MainViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
    authRepository: AuthRepository,
    private val prompt: NotificationPromptController,
) : ViewModel() {

    val notificationPrompt: StateFlow<PromptReason?> = prompt.request

    fun notificationsNotNow() = viewModelScope.launch { prompt.notNow() }
    fun onNotificationPermissionResult(granted: Boolean) = viewModelScope.launch { prompt.onPermissionResult(granted) }

    val currentUser: StateFlow<AuthUser?> = authRepository.currentUser

    val settings: StateFlow<AppSettings?> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _externalRequest = MutableStateFlow<ExternalRequest?>(null)
    val externalRequest: StateFlow<ExternalRequest?> = _externalRequest.asStateFlow()

    fun setExternalRequest(request: ExternalRequest) = _externalRequest.update { request }
    fun clearExternalRequest() = _externalRequest.update { null }
}
