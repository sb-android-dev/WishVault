package com.sbdev.example.mywishlist.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sbdev.example.mywishlist.domain.model.AppSettings
import com.sbdev.example.mywishlist.domain.model.SortOrder
import com.sbdev.example.mywishlist.domain.model.ThemeMode
import com.sbdev.example.mywishlist.domain.model.Wishlist
import com.sbdev.example.mywishlist.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    @ApplicationContext context: Context,
) : SettingsRepository {

    private val store = context.settingsStore

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val CURRENCY = stringPreferencesKey("currency")
        val SELECTED_LIST = longPreferencesKey("selected_list")
        val SORT = stringPreferencesKey("sort_order")
        val GRID = booleanPreferencesKey("grid_layout")
    }

    override val settings: Flow<AppSettings> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            val defaults = AppSettings()
            AppSettings(
                themeMode = p[Keys.THEME]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                    ?: defaults.themeMode,
                dynamicColor = p[Keys.DYNAMIC_COLOR] ?: defaults.dynamicColor,
                currencyCode = p[Keys.CURRENCY] ?: defaults.currencyCode,
                selectedListId = p[Keys.SELECTED_LIST] ?: Wishlist.DEFAULT_ID,
                sortOrder = SortOrder.fromName(p[Keys.SORT]),
                gridLayout = p[Keys.GRID] ?: defaults.gridLayout,
            )
        }

    override suspend fun setThemeMode(mode: ThemeMode) { store.edit { it[Keys.THEME] = mode.name } }
    override suspend fun setDynamicColor(enabled: Boolean) { store.edit { it[Keys.DYNAMIC_COLOR] = enabled } }
    override suspend fun setCurrency(code: String) { store.edit { it[Keys.CURRENCY] = code } }
    override suspend fun setSelectedList(id: Long) { store.edit { it[Keys.SELECTED_LIST] = id } }
    override suspend fun setSortOrder(order: SortOrder) { store.edit { it[Keys.SORT] = order.name } }
    override suspend fun setGridLayout(enabled: Boolean) { store.edit { it[Keys.GRID] = enabled } }
}
