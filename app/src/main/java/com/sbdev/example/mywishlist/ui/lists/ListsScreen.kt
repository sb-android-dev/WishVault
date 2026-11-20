package com.sbdev.example.mywishlist.ui.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.domain.model.Wishlist
import com.sbdev.example.mywishlist.domain.model.WishlistSummary
import com.sbdev.example.mywishlist.domain.repository.SettingsRepository
import com.sbdev.example.mywishlist.domain.repository.WishlistRepository
import com.sbdev.example.mywishlist.ui.components.money
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ListsUiState(val lists: List<WishlistSummary> = emptyList(), val selectedId: Long = Wishlist.DEFAULT_ID)

@HiltViewModel
class ListsViewModel @Inject constructor(
    private val repository: WishlistRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<ListsUiState> = combine(repository.observeLists(), settings.settings) { lists, s ->
        ListsUiState(lists, s.selectedListId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListsUiState())

    fun select(id: Long) {
        viewModelScope.launch { settings.setSelectedList(id) }
    }

    fun save(list: Wishlist, selectAfter: Boolean) {
        viewModelScope.launch {
            val id = repository.upsert(list)
            if (selectAfter) settings.setSelectedList(id)
        }
    }

    fun delete(list: Wishlist) {
        viewModelScope.launch {
            if (state.value.selectedId == list.id) settings.setSelectedList(Wishlist.DEFAULT_ID)
            repository.delete(list.id)
        }
    }
}

private val EMOJI_CHOICES = listOf("🎁", "🎂", "🎄", "🏠", "💻", "👗", "✈️", "📚", "🎮", "💍", "👶", "🛒", "🏋️", "🎧", "🚗", "⭐")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListsRoot(onBack: () -> Unit, viewModel: ListsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Wishlist?>(null) }
    var deleting by remember { mutableStateOf<WishlistSummary?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_lists)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = Wishlist(name = "") },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(stringResource(R.string.action_new_list)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 88.dp)) {
            items(state.lists, key = { it.wishlist.id }) { summary ->
                val list = summary.wishlist
                ListItem(
                    leadingContent = { Text(list.emoji, fontSize = 28.sp) },
                    headlineContent = { Text(list.name) },
                    supportingContent = { Text(stringResource(R.string.list_summary, summary.pendingCount, money(summary.pendingTotal))) },
                    trailingContent = {
                        androidx.compose.foundation.layout.Row {
                            if (list.id == state.selectedId) {
                                Icon(Icons.Filled.Check, stringResource(R.string.current_list), tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
                            }
                            IconButton(onClick = { editing = list }) { Icon(Icons.Outlined.Edit, stringResource(R.string.action_edit)) }
                            if (list.id != Wishlist.DEFAULT_ID) {
                                IconButton(onClick = { deleting = summary }) { Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete)) }
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        viewModel.select(list.id)
                        onBack()
                    },
                )
            }
        }
    }

    editing?.let { list ->
        var name by remember(list) { mutableStateOf(list.name) }
        var emoji by remember(list) { mutableStateOf(list.emoji) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(if (list.id == 0L) R.string.action_new_list else R.string.edit_list)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(40) },
                        label = { Text(stringResource(R.string.field_name)) },
                        placeholder = { Text(stringResource(R.string.list_name_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EMOJI_CHOICES.forEach { e ->
                            FilterChip(selected = e == emoji, onClick = { emoji = e }, label = { Text(e, fontSize = 18.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.save(list.copy(name = name.trim(), emoji = emoji), selectAfter = list.id == 0L)
                        editing = null
                    },
                    enabled = name.isNotBlank(),
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    deleting?.let { summary ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_list_title, summary.wishlist.name)) },
            text = { Text(stringResource(R.string.delete_list_message)) },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(summary.wishlist); deleting = null }) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
