package com.sbdev.project.wishvault.ui.settings

import android.net.Uri
import android.content.Intent
import android.provider.Settings
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sbdev.project.wishvault.reminders.Notifications
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.sbdev.project.wishvault.domain.auth.AuthRepository
import com.sbdev.project.wishvault.domain.auth.AuthUser
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.CurrencyExchange
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.CircularProgressIndicator
import com.sbdev.project.wishvault.data.sync.AccountSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sbdev.project.wishvault.BuildConfig
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.domain.model.AppSettings
import com.sbdev.project.wishvault.domain.model.ThemeMode
import com.sbdev.project.wishvault.domain.repository.BackupRepository
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.url.LinkResolutionScheduler
import com.sbdev.project.wishvault.data.pricecheck.PriceCheckScheduler
import com.sbdev.project.wishvault.reminders.ReminderScheduler
import kotlinx.coroutines.flow.first
import androidx.compose.material.icons.outlined.Sync
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import com.sbdev.project.wishvault.data.remote.ApiError
import com.sbdev.project.wishvault.data.remote.ApiResult
import com.sbdev.project.wishvault.data.remote.WishVaultApi
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Currency
import javax.inject.Inject

sealed interface SettingsMessage {
    data class Exported(val count: Int) : SettingsMessage
    data class Imported(val count: Int) : SettingsMessage
    data class CsvExported(val count: Int) : SettingsMessage
    data class Failed(val reason: String?) : SettingsMessage
    data object PriceCheckStarted : SettingsMessage
}

/** Where the user is in signing out. */
sealed interface SignOutStep {
    data object Idle : SignOutStep

    /** Asking to confirm; [localPhotos] items have photos that aren't backed up yet. */
    data class Confirm(val localPhotos: Int) : SignOutStep

    /** Uploading pending changes before signing out. */
    data object Uploading : SignOutStep

    /** Some changes couldn't be uploaded; signing out anyway loses them. */
    data class Unsynced(val changes: Int) : SignOutStep
}

/** Where the user is in deleting their account. */
sealed interface DeleteAccountStep {
    data object Idle : DeleteAccountStep

    /** Asking to confirm. */
    data object Confirm : DeleteAccountStep

    /** Waiting for the server; can't be cancelled. */
    data object Deleting : DeleteAccountStep

    /** The server couldn't delete it; nothing changed on the phone. */
    data class Failed(val offline: Boolean) : DeleteAccountStep
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val backup: BackupRepository,
    private val reminders: ReminderScheduler,
    private val linkResolution: LinkResolutionScheduler,
    private val priceCheck: PriceCheckScheduler,
    private val auth: AuthRepository,
    private val session: AccountSession,
    private val api: WishVaultApi,
) : ViewModel() {

    val state: StateFlow<AppSettings> = settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val account: StateFlow<AuthUser?> = auth.currentUser

    /** The Developer tools are shown only to accounts the server marks as developers. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val developer: StateFlow<Boolean> = auth.currentUser.map { it?.uid }.distinctUntilChanged()
        .mapLatest { uid -> uid != null && (api.me() as? ApiResult.Success)?.value?.developer == true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _signOutStep = MutableStateFlow<SignOutStep>(SignOutStep.Idle)
    val signOutStep: StateFlow<SignOutStep> = _signOutStep
    private var signOutJob: Job? = null

    fun requestSignOut() {
        signOutJob?.cancel()
        signOutJob = viewModelScope.launch { _signOutStep.value = SignOutStep.Confirm(session.localPhotoCount()) }
    }

    /**
     * Uploads pending changes, then signs out and clears this phone's copy of the data (it's in
     * the account). If something couldn't be uploaded, asks first.
     */
    fun confirmSignOut() {
        signOutJob?.cancel()
        signOutJob = viewModelScope.launch {
            _signOutStep.value = SignOutStep.Uploading
            val check = session.prepareSignOut()
            if (check.unsyncedChanges == 0) finishSignOut() else _signOutStep.value = SignOutStep.Unsynced(check.unsyncedChanges)
        }
    }

    fun signOutAnyway() {
        signOutJob?.cancel()
        signOutJob = viewModelScope.launch { finishSignOut() }
    }

    fun cancelSignOut() {
        signOutJob?.cancel()
        _signOutStep.value = SignOutStep.Idle
    }

    /** The app shows the sign-in screen as soon as the user is signed out. */
    private suspend fun finishSignOut() {
        session.signOut()
        _signOutStep.value = SignOutStep.Idle
    }

    private val _deleteAccountStep = MutableStateFlow<DeleteAccountStep>(DeleteAccountStep.Idle)
    val deleteAccountStep: StateFlow<DeleteAccountStep> = _deleteAccountStep

    fun requestDeleteAccount() {
        if (_deleteAccountStep.value != DeleteAccountStep.Deleting) _deleteAccountStep.value = DeleteAccountStep.Confirm
    }

    /** The app shows the sign-in screen as soon as the account is gone. */
    fun confirmDeleteAccount() {
        if (_deleteAccountStep.value == DeleteAccountStep.Deleting) return
        _deleteAccountStep.value = DeleteAccountStep.Deleting
        viewModelScope.launch {
            _deleteAccountStep.value = when (val result = session.deleteAccount()) {
                is ApiResult.Success -> DeleteAccountStep.Idle
                is ApiResult.Failure -> DeleteAccountStep.Failed(offline = result.error is ApiError.Network)
            }
        }
    }

    fun cancelDeleteAccount() {
        if (_deleteAccountStep.value != DeleteAccountStep.Deleting) _deleteAccountStep.value = DeleteAccountStep.Idle
    }

    private val messages = Channel<SettingsMessage>(Channel.BUFFERED)
    val messageFlow: Flow<SettingsMessage> = messages.receiveAsFlow()

    fun setTheme(mode: ThemeMode) = viewModelScope.launch { settings.setThemeMode(mode) }
    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settings.setDynamicColor(enabled) }
    fun setCurrency(code: String) = viewModelScope.launch { settings.setCurrency(code) }

    fun exportJson(uri: Uri) = viewModelScope.launch {
        messages.send(backup.exportJson(uri).fold({ SettingsMessage.Exported(it) }, { SettingsMessage.Failed(it.message) }))
    }

    fun importJson(uri: Uri) = viewModelScope.launch {
        val result = backup.importJson(uri)
        if (result.isSuccess) {
            reminders.resyncAll()
            linkResolution.schedulePending()
        }
        messages.send(result.fold({ SettingsMessage.Imported(it) }, { SettingsMessage.Failed(it.message) }))
    }

    fun exportCsv(uri: Uri) = viewModelScope.launch {
        messages.send(backup.exportCsv(uri).fold({ SettingsMessage.CsvExported(it) }, { SettingsMessage.Failed(it.message) }))
    }

    /* Developer tools (accounts the server marks as developers) ------------------------------ */

    fun checkPricesNow() = viewModelScope.launch {
        priceCheck.checkNow(developer = true)
        messages.send(SettingsMessage.PriceCheckStarted)
    }

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoot(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val developer by viewModel.developer.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val signOutStep by viewModel.signOutStep.collectAsStateWithLifecycle()
    val deleteAccountStep by viewModel.deleteAccountStep.collectAsStateWithLifecycle()

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(viewModel::exportJson)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::importJson)
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let(viewModel::exportCsv)
    }

    val res = androidx.compose.ui.platform.LocalContext.current.resources
    LaunchedEffect(Unit) {
        viewModel.messageFlow.collect { msg ->
            val text = when (msg) {
                is SettingsMessage.Exported -> res.getQuantityString(R.plurals.msg_backup_saved, msg.count, msg.count)
                is SettingsMessage.Imported -> res.getQuantityString(R.plurals.msg_backup_restored, msg.count, msg.count)
                is SettingsMessage.CsvExported -> res.getQuantityString(R.plurals.msg_csv_saved, msg.count, msg.count)
                is SettingsMessage.Failed -> res.getString(R.string.msg_failed, msg.reason ?: "")
                SettingsMessage.PriceCheckStarted -> res.getString(R.string.msg_price_check_started)
            }
            snackbar.showSnackbar(text)
        }
    }

    SettingsScreen(
        settings = settings,
        account = account,
        developer = developer,
        signOutStep = signOutStep,
        snackbarHostState = snackbar,
        onBack = onBack,
        onRequestSignOut = viewModel::requestSignOut,
        onConfirmSignOut = viewModel::confirmSignOut,
        onSignOutAnyway = viewModel::signOutAnyway,
        onCancelSignOut = viewModel::cancelSignOut,
        deleteAccountStep = deleteAccountStep,
        onRequestDeleteAccount = viewModel::requestDeleteAccount,
        onConfirmDeleteAccount = viewModel::confirmDeleteAccount,
        onCancelDeleteAccount = viewModel::cancelDeleteAccount,
        onSetTheme = { viewModel.setTheme(it) },
        onSetDynamicColor = { viewModel.setDynamicColor(it) },
        onSetCurrency = { viewModel.setCurrency(it) },
        onBackup = { exportLauncher.launch("wishvault-backup-${LocalDate.now()}.json") },
        onRestore = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
        onExportCsv = { csvLauncher.launch("wishvault-${LocalDate.now()}.csv") },
        onCheckPricesNow = { viewModel.checkPricesNow() },
    )
}

/**
 * Settings, without the ViewModel or file pickers. [account] null: signed out (no Account
 * section; the app then shows sign-in instead). [developer]: the account may use Developer tools.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    account: AuthUser?,
    developer: Boolean,
    signOutStep: SignOutStep,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onRequestSignOut: () -> Unit,
    onConfirmSignOut: () -> Unit,
    onSignOutAnyway: () -> Unit,
    onCancelSignOut: () -> Unit,
    onSetTheme: (ThemeMode) -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onSetCurrency: (String) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onExportCsv: () -> Unit,
    onCheckPricesNow: () -> Unit,
    deleteAccountStep: DeleteAccountStep = DeleteAccountStep.Idle,
    onRequestDeleteAccount: () -> Unit = {},
    onConfirmDeleteAccount: () -> Unit = {},
    onCancelDeleteAccount: () -> Unit = {},
) {
    val uriHandler = LocalUriHandler.current
    var themeDialog by rememberSaveable { mutableStateOf(false) }
    var currencyDialog by rememberSaveable { mutableStateOf(false) }
    var confirmRestore by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            account?.let { user ->
                Header(stringResource(R.string.settings_account))
                ListItem(
                    headlineContent = { Text(user.displayName ?: user.email ?: stringResource(R.string.account_google)) },
                    supportingContent = user.email?.takeIf { user.displayName != null }?.let { email -> { Text(email) } },
                    leadingContent = { AccountAvatar(user.photoUrl) },
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_sign_out)) },
                    supportingContent = { Text(stringResource(R.string.settings_sign_out_desc)) },
                    leadingContent = { Icon(Icons.AutoMirrored.Outlined.Logout, null) },
                    modifier = Modifier.clickable(onClick = onRequestSignOut),
                )
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.settings_delete_account), color = MaterialTheme.colorScheme.error)
                    },
                    supportingContent = { Text(stringResource(R.string.settings_delete_account_desc)) },
                    leadingContent = { Icon(Icons.Outlined.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
                    modifier = Modifier.clickable(onClick = onRequestDeleteAccount),
                )
            }

            NotificationsRow()

            Header(stringResource(R.string.settings_appearance))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_theme)) },
                supportingContent = { Text(themeLabel(settings.themeMode)) },
                leadingContent = { Icon(Icons.Outlined.Contrast, null) },
                modifier = Modifier.clickable { themeDialog = true },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                    supportingContent = { Text(stringResource(R.string.settings_dynamic_color_desc)) },
                    leadingContent = { Icon(Icons.Outlined.Palette, null) },
                    trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = onSetDynamicColor) },
                    modifier = Modifier.clickable { onSetDynamicColor(!settings.dynamicColor) },
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_currency)) },
                supportingContent = { Text(currencyLabel(settings.currencyCode)) },
                leadingContent = { Icon(Icons.Outlined.CurrencyExchange, null) },
                modifier = Modifier.clickable { currencyDialog = true },
            )

            Header(stringResource(R.string.settings_data))
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup)) },
                supportingContent = { Text(stringResource(R.string.settings_backup_desc)) },
                leadingContent = { Icon(Icons.Outlined.Backup, null) },
                modifier = Modifier.clickable(onClick = onBackup),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_restore)) },
                supportingContent = { Text(stringResource(R.string.settings_restore_desc)) },
                leadingContent = { Icon(Icons.Outlined.Restore, null) },
                modifier = Modifier.clickable { confirmRestore = true },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_export_csv)) },
                supportingContent = { Text(stringResource(R.string.settings_export_csv_desc)) },
                leadingContent = { Icon(Icons.Outlined.TableChart, null) },
                modifier = Modifier.clickable(onClick = onExportCsv),
            )

            if (developer) {
                Header(stringResource(R.string.settings_debug))
                ListItem(
                    headlineContent = { Text(stringResource(R.string.debug_check_prices)) },
                    supportingContent = { Text(stringResource(R.string.debug_check_prices_desc)) },
                    leadingContent = { Icon(Icons.Outlined.Sync, null) },
                    modifier = Modifier.clickable(onClick = onCheckPricesNow),
                )
            }

            Header(stringResource(R.string.settings_about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.app_name)) },
                supportingContent = { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) },
                leadingContent = { Icon(Icons.Outlined.Info, null) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_privacy_policy)) },
                supportingContent = { Text(stringResource(R.string.settings_privacy_policy_desc)) },
                leadingContent = { Icon(Icons.Outlined.Policy, null) },
                modifier = Modifier.clickable { uriHandler.openUri(PRIVACY_POLICY_URL) },
            )
        }
    }

    if (themeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selected = settings.themeMode,
            label = { themeLabel(it) },
            onSelect = { onSetTheme(it); themeDialog = false },
            onDismiss = { themeDialog = false },
        )
    }
    if (currencyDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_currency),
            options = Money.supportedCurrencies,
            selected = settings.currencyCode,
            label = { currencyLabel(it) },
            onSelect = { onSetCurrency(it); currencyDialog = false },
            onDismiss = { currencyDialog = false },
        )
    }
    SignOutDialogs(
        step = signOutStep,
        onConfirm = onConfirmSignOut,
        onSignOutAnyway = onSignOutAnyway,
        onCancel = onCancelSignOut,
    )
    DeleteAccountDialogs(
        step = deleteAccountStep,
        onConfirm = onConfirmDeleteAccount,
        onCancel = onCancelDeleteAccount,
    )
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text(stringResource(R.string.restore_confirm_title)) },
            text = { Text(stringResource(R.string.restore_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    onRestore()
                }) { Text(stringResource(R.string.action_choose_file)) }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/**
 * Whether the app may post notifications (price drops, reminders). When it can't, tapping opens
 * the system settings for the app: the app only asks itself at a few moments and stops after a
 * denial (see NotificationPromptController).
 */
@Composable
private fun NotificationsRow() {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Notifications.canPost(context)) }
    LifecycleResumeEffect(Unit) {
        allowed = Notifications.canPost(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose {}
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_notifications)) },
        supportingContent = {
            Text(stringResource(if (allowed) R.string.settings_notifications_on else R.string.settings_notifications_off))
        },
        leadingContent = {
            Icon(if (allowed) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff, null)
        },
        modifier = if (allowed) Modifier else Modifier.clickable {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        },
    )
}

@Composable
private fun SignOutDialogs(
    step: SignOutStep,
    onConfirm: () -> Unit,
    onSignOutAnyway: () -> Unit,
    onCancel: () -> Unit,
) {
    val cancel = @Composable { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } }
    when (step) {
        SignOutStep.Idle -> Unit
        is SignOutStep.Confirm -> AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(stringResource(R.string.sign_out_confirm_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.sign_out_confirm_message))
                    if (step.localPhotos > 0) {
                        Text(
                            pluralStringResource(R.plurals.sign_out_photos_warning, step.localPhotos, step.localPhotos),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_sign_out)) } },
            dismissButton = cancel,
        )
        SignOutStep.Uploading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.sign_out_uploading_title)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.sign_out_uploading_message))
                }
            },
            confirmButton = {},
            dismissButton = cancel,
        )
        is SignOutStep.Unsynced -> AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(stringResource(R.string.sign_out_unsynced_title)) },
            text = { Text(pluralStringResource(R.plurals.sign_out_unsynced_message, step.changes, step.changes)) },
            confirmButton = {
                TextButton(onClick = onSignOutAnyway) {
                    Text(stringResource(R.string.action_sign_out_anyway), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = cancel,
        )
    }
}

/** The public privacy policy, served by the backend (Play links to the same page). */
private val PRIVACY_POLICY_URL = BuildConfig.API_BASE_URL + "privacy"

@Composable
private fun DeleteAccountDialogs(
    step: DeleteAccountStep,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val cancel = @Composable { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } }
    val delete = @Composable { label: Int ->
        TextButton(onClick = onConfirm) { Text(stringResource(label), color = MaterialTheme.colorScheme.error) }
    }
    when (step) {
        DeleteAccountStep.Idle -> Unit
        DeleteAccountStep.Confirm -> AlertDialog(
            onDismissRequest = onCancel,
            icon = { Icon(Icons.Outlined.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.delete_account_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.delete_account_message))
                    Text(stringResource(R.string.delete_account_backup_hint))
                }
            },
            confirmButton = { delete(R.string.action_delete_account) },
            dismissButton = cancel,
        )
        DeleteAccountStep.Deleting -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.delete_account_progress_title)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.delete_account_progress_message))
                }
            },
            confirmButton = {},
        )
        is DeleteAccountStep.Failed -> AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(stringResource(R.string.delete_account_failed_title)) },
            text = {
                Text(stringResource(if (step.offline) R.string.delete_account_failed_offline else R.string.delete_account_failed_message))
            },
            confirmButton = { delete(R.string.action_try_again) },
            dismissButton = cancel,
        )
    }
}

/** The Google profile photo, or a generic account icon when there is none (or it fails to load). */
@Composable
private fun AccountAvatar(photoUrl: String?) {
    var loaded by remember(photoUrl) { mutableStateOf(false) }
    Box(Modifier.size(40.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
        if (!loaded) Icon(Icons.Outlined.AccountCircle, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (photoUrl != null) {
            AsyncImage(
                model = photoUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onState = { loaded = it is AsyncImagePainter.State.Success },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun themeLabel(mode: ThemeMode) = stringResource(
    when (mode) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
    }
)

private fun currencyLabel(code: String): String =
    runCatching { "${Currency.getInstance(code).displayName} (${Money.symbol(code)})" }.getOrDefault(code)

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { option ->
                    androidx.compose.foundation.layout.Row(
                        Modifier.clickable { onSelect(option) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = { onSelect(option) })
                        Text(label(option))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
