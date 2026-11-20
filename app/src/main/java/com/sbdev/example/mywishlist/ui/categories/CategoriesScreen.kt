package com.sbdev.example.mywishlist.ui.categories

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.core.ColorUtils
import com.sbdev.example.mywishlist.domain.model.Category
import com.sbdev.example.mywishlist.domain.repository.CategoryRepository
import com.sbdev.example.mywishlist.ui.components.CategoryIcon
import com.sbdev.example.mywishlist.ui.components.CategoryIcons
import com.sbdev.example.mywishlist.ui.components.SelectField
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CategoriesUiState(
    val categories: List<Category> = emptyList(),
    val counts: Map<Long, Int> = emptyMap(),
)

@HiltViewModel
class CategoriesViewModel @Inject constructor(
    private val repository: CategoryRepository,
) : ViewModel() {

    val state: StateFlow<CategoriesUiState> = combine(
        repository.observeCategories(),
        repository.observeItemCounts(),
    ) { categories, counts -> CategoriesUiState(categories, counts) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    fun save(category: Category) {
        viewModelScope.launch { repository.upsert(category) }
    }

    fun delete(category: Category, reassignTo: Category) {
        viewModelScope.launch { repository.delete(category, reassignTo.id) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesRoot(onBack: () -> Unit, viewModel: CategoriesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_categories)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = Category(name = "", color = ColorUtils.categoryPalette.first(), iconKey = "other")
            }) { Icon(Icons.Filled.Add, stringResource(R.string.action_add_category)) }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 88.dp)) {
            items(state.categories, key = { it.id }) { category ->
                val count = state.counts[category.id] ?: 0
                ListItem(
                    headlineContent = { Text(category.name) },
                    supportingContent = { Text(pluralStringResource(R.plurals.item_count, count, count)) },
                    leadingContent = { CategoryIcon(category) },
                    trailingContent = {
                        if (state.categories.size > 1) {
                            IconButton(onClick = { deleting = category }) {
                                Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete))
                            }
                        }
                    },
                    modifier = Modifier.clickable { editing = category },
                )
            }
        }
    }

    editing?.let { category ->
        CategoryDialog(
            initial = category,
            onDismiss = { editing = null },
            onSave = { viewModel.save(it); editing = null },
        )
    }

    deleting?.let { category ->
        val others = state.categories.filter { it.id != category.id }
        var target by remember(category) { mutableStateOf(others.firstOrNull { it.iconKey == "other" } ?: others.first()) }
        val count = state.counts[category.id] ?: 0
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_category_title, category.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (count > 0) {
                        Text(pluralStringResource(R.plurals.delete_category_move, count, count))
                        SelectField(
                            label = stringResource(R.string.move_items_to),
                            selectedText = target.name,
                            options = others,
                            optionText = { it.name },
                            onSelect = { target = it },
                            optionLeading = { CategoryIcon(it, size = 28.dp) },
                        )
                    } else {
                        Text(stringResource(R.string.delete_category_empty))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(category, target); deleting = null }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun CategoryDialog(initial: Category, onDismiss: () -> Unit, onSave: (Category) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var color by remember { mutableStateOf(initial.color) }
    var icon by remember { mutableStateOf(initial.iconKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.id == 0L) R.string.action_add_category else R.string.edit_category)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(30) },
                    label = { Text(stringResource(R.string.field_name)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.field_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorUtils.categoryPalette.forEach { c ->
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color(c)).clickable { color = c }
                                .then(
                                    if (c == color) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    else Modifier
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (c == color) Icon(Icons.Filled.Check, null, tint = Color.Black.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Text(stringResource(R.string.field_icon), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CategoryIcons.all.keys.forEach { key ->
                        val preview = Category(name = "", color = color, iconKey = key)
                        Box(
                            Modifier.clip(CircleShape).clickable { icon = key }
                                .then(
                                    if (key == icon) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                    else Modifier
                                )
                                .padding(2.dp),
                        ) { CategoryIcon(preview, size = 36.dp) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(initial.copy(name = name.trim(), color = color, iconKey = icon)) },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
