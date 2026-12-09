package com.sbdev.project.wishvault.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.test.platform.app.InstrumentationRegistry
import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.WishItem

/** Data and string lookups shared by the Compose UI tests. */
object UiTestData {
    val electronics = Category(id = 1, name = "Electronics", color = 0xFF2E7D32.toInt(), iconKey = "mobile")

    /** An item with an active price-drop alert: [previous] → [price]. */
    fun drop(id: Long, name: String, price: Double, previous: Double, currency: String = "INR") = WishItem(
        id = id,
        name = name,
        price = price,
        previousPrice = previous,
        initialPrice = previous,
        category = electronics,
        currency = currency,
        hasUnreadDrop = true,
    )

    fun item(id: Long, name: String, price: Double = 999.0) = WishItem(id = id, name = name, price = price, category = electronics, currency = "INR")

    private val resources get() = InstrumentationRegistry.getInstrumentation().targetContext.resources

    fun str(@StringRes id: Int, vararg args: Any): String = resources.getString(id, *args)

    fun plural(@PluralsRes id: Int, count: Int): String = resources.getQuantityString(id, count, count)
}
