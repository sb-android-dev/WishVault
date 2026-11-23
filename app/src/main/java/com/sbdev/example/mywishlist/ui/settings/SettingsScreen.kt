package com.sbdev.example.mywishlist.ui.settings

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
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
import com.sbdev.example.mywishlist.BuildConfig
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.core.Money
import com.sbdev.example.mywishlist.domain.model.AppSettings
import com.sbdev.example.mywishlist.domain.model.ThemeMode
import com.sbdev.example.mywishlist.domain.repository.BackupRepository
import com.sbdev.example.mywishlist.domain.repository.SettingsRepository
import com.sbdev.example.mywishlist.domain.url.LinkResolutionScheduler
import com.sbdev.example.mywishlist.data.pricecheck.PriceCheckScheduler
import com.sbdev.example.mywishlist.domain.repository.WishItemRepository
import com.sbdev.example.mywishlist.reminders.ReminderScheduler
import kotlinx.coroutines.flow.first
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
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
    data class SimulatedDrop(val name: String, val formattedPrice: String) : SettingsMessage
    data object NothingToSimulate : SettingsMessage
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val backup: BackupRepository,
    private val reminders: ReminderScheduler,
    private val linkResolution: LinkResolutionScheduler,
    private val priceCheck: PriceCheckScheduler,
    private val items: WishItemRepository,
) : ViewModel() {

    val state: StateFlow<AppSettings> = settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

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

    /* Debug tools (debug builds only) ------------------------------------------------------ */

    fun checkPricesNow() = viewModelScope.launch {
        priceCheck.checkNow()
        messages.send(SettingsMessage.PriceCheckStarted)
    }

    /** Takes 10% off one wishlist item through the same path a real price drop uses. */
    fun simulatePriceDrop() = viewModelScope.launch {
        val item = items.observeAllItems().first().firstOrNull { !it.isPurchased && it.price >= 1 }
        if (item == null) {
            messages.send(SettingsMessage.NothingToSimulate)
            return@launch
        }
        val dropped = kotlin.math.floor(item.price * 0.9)
        items.recordPriceCheck(item.id, dropped, System.currentTimeMillis())
        messages.send(SettingsMessage.SimulatedDrop(item.name, Money.format(dropped, item.currency ?: state.value.currencyCode)))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoot(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var themeDialog by rememberSaveable { mutableStateOf(false) }
    var currencyDialog by rememberSaveable { mutableStateOf(false) }
    var confirmRestore by rememberSaveable { mutableStateOf(false) }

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
                is SettingsMessage.SimulatedDrop -> res.getString(R.string.msg_simulated_drop, msg.name, msg.formattedPrice)
                SettingsMessage.NothingToSimulate -> res.getString(R.string.msg_nothing_to_simulate)
            }
            snackbar.showSnackbar(text)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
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
                    trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = { viewModel.setDynamicColor(it) }) },
                    modifier = Modifier.clickable { viewModel.setDynamicColor(!settings.dynamicColor) },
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
                modifier = Modifier.clickable { exportLauncher.launch("wishvault-backup-${LocalDate.now()}.json") },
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
                modifier = Modifier.clickable { csvLauncher.launch("wishvault-${LocalDate.now()}.csv") },
            )

            if (BuildConfig.DEBUG) {
                Header(stringResource(R.string.settings_debug))
                ListItem(
                    headlineContent = { Text(stringResource(R.string.debug_check_prices)) },
                    supportingContent = { Text(stringResource(R.string.debug_check_prices_desc)) },
                    leadingContent = { Icon(Icons.Outlined.Sync, null) },
                    modifier = Modifier.clickable { viewModel.checkPricesNow() },
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.debug_simulate_drop)) },
                    supportingContent = { Text(stringResource(R.string.debug_simulate_drop_desc)) },
                    leadingContent = { Icon(Icons.AutoMirrored.Outlined.TrendingDown, null) },
                    modifier = Modifier.clickable { viewModel.simulatePriceDrop() },
                )
            }

            Header(stringResource(R.string.settings_about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.app_name)) },
                supportingContent = { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) },
                leadingContent = { Icon(Icons.Outlined.Info, null) },
            )
        }
    }

    if (themeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selected = settings.themeMode,
            label = { themeLabel(it) },
            onSelect = { viewModel.setTheme(it); themeDialog = false },
            onDismiss = { themeDialog = false },
        )
    }
    if (currencyDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_currency),
            options = Money.supportedCurrencies,
            selected = settings.currencyCode,
            label = { currencyLabel(it) },
            onSelect = { viewModel.setCurrency(it); currencyDialog = false },
            onDismiss = { currencyDialog = false },
        )
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text(stringResource(R.string.restore_confirm_title)) },
            text = { Text(stringResource(R.string.restore_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }) { Text(stringResource(R.string.action_choose_file)) }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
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
