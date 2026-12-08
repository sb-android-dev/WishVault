package com.sbdev.project.wishvault.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.sbdev.project.wishvault.MainActivity
import com.sbdev.project.wishvault.R
import com.sbdev.project.wishvault.core.Money
import com.sbdev.project.wishvault.di.ApplicationScope
import com.sbdev.project.wishvault.domain.model.Totals
import com.sbdev.project.wishvault.domain.model.WishItem
import com.sbdev.project.wishvault.ui.theme.DarkColors
import com.sbdev.project.wishvault.ui.theme.LightColors
import androidx.glance.material3.ColorProviders
import com.sbdev.project.wishvault.domain.repository.SettingsRepository
import com.sbdev.project.wishvault.domain.repository.WishItemRepository
import com.sbdev.project.wishvault.domain.repository.WishlistRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun items(): WishItemRepository
    fun lists(): WishlistRepository
    fun settings(): SettingsRepository
}

private data class WidgetData(
    val listName: String,
    val total: String,
    val items: List<Pair<String, String>>,
)

private val WidgetColors = ColorProviders(light = LightColors, dark = DarkColors)

/** Home-screen widget: the selected list's top pending items and total. */
class WishlistWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = loadData(context)
        provideContent { GlanceTheme(colors = WidgetColors) { Content(data) } }
    }

    private suspend fun loadData(context: Context): WidgetData {
        val entry = EntryPointAccessors.fromApplication(context, WidgetEntryPoint::class.java)
        val settings = entry.settings().settings.first()
        val list = entry.lists().observeList(settings.selectedListId).first()
        val pending = entry.items().observeItems(settings.selectedListId).first().filterNot { it.isPurchased }
        val top = pending.sortedWith(compareByDescending<WishItem> { it.priority.value }.thenByDescending { it.createdAt })
            .take(MAX_ITEMS)
        return WidgetData(
            listName = list?.let { "${it.emoji} ${it.name}" } ?: context.getString(R.string.app_name),
            total = Money.formatAll(Totals.of(pending).inCurrencies(settings.currencyCode)),
            items = top.map { it.name to Money.format(it.price, it.currency ?: settings.currencyCode) },
        )
    }

    @Composable
    private fun Content(data: WidgetData) {
        Column(
            modifier = GlanceModifier.fillMaxSize()
                .background(GlanceTheme.colors.widgetBackground)
                .cornerRadius(16.dp)
                .padding(12.dp)
                .clickable(actionStartActivity<MainActivity>()),
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = data.listName,
                        maxLines = 1,
                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    )
                    Text(
                        text = data.total,
                        style = TextStyle(color = GlanceTheme.colors.primary, fontWeight = FontWeight.Medium, fontSize = 13.sp),
                    )
                }
                Box(
                    modifier = GlanceModifier.size(36.dp).cornerRadius(18.dp)
                        .background(GlanceTheme.colors.primaryContainer)
                        .clickable(
                            actionStartActivity<MainActivity>(
                                actionParametersOf(ActionParameters.Key<Boolean>(MainActivity.EXTRA_ADD_ITEM) to true)
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        provider = ImageProvider(R.drawable.ic_widget_add),
                        contentDescription = "Add item",
                        modifier = GlanceModifier.size(20.dp),
                    )
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            if (data.items.isEmpty()) {
                Text(
                    text = "Nothing on your list yet",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                )
            } else {
                LazyColumn {
                    items(data.items) { (name, price) ->
                        Row(
                            modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = name,
                                maxLines = 1,
                                modifier = GlanceModifier.defaultWeight(),
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp),
                            )
                            Spacer(GlanceModifier.width(8.dp))
                            Text(
                                text = price,
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_ITEMS = 6

    }
}

class WishlistWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WishlistWidget()
}

/** Refreshes widgets whenever items, lists or settings change. */
@Singleton
class WidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val items: WishItemRepository,
    private val lists: WishlistRepository,
    private val settings: SettingsRepository,
) {
    @OptIn(FlowPreview::class)
    fun start() {
        combine(items.observeAllItems(), lists.observeLists(), settings.settings) { a, b, c -> Triple(a, b, c) }
            .distinctUntilChanged()
            .debounce(500)
            .onEach { runCatching { WishlistWidget().updateAll(context) } }
            .launchIn(scope)
    }
}
