package com.sbdev.project.wishvault

import com.sbdev.project.wishvault.domain.model.Category
import com.sbdev.project.wishvault.domain.model.Priority
import com.sbdev.project.wishvault.domain.model.WishItem

val electronics = Category(id = 1, name = "Electronics", color = 0xFF88F28B.toInt(), iconKey = "electronics")
val books = Category(id = 2, name = "Books", color = 0xFFB39DDB.toInt(), iconKey = "books")

fun item(
    id: Long,
    name: String = "Item $id",
    price: Double = 100.0,
    category: Category = electronics,
    priority: Priority = Priority.MEDIUM,
    purchased: Boolean = false,
    purchasedAt: Long? = null,
    createdAt: Long = id * 1000,
    targetDate: Long? = null,
    targetPrice: Double? = null,
    note: String = "",
    currency: String? = null,
) = WishItem(
    id = id,
    name = name,
    price = price,
    category = category,
    priority = priority,
    isPurchased = purchased,
    purchasedAt = purchasedAt,
    createdAt = createdAt,
    targetDate = targetDate,
    targetPrice = targetPrice,
    note = note,
    currency = currency,
)
