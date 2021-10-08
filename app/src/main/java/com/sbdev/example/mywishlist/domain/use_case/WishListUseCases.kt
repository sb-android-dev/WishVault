package com.sbdev.example.mywishlist.domain.use_case

data class WishListUseCases(
    val getItems: GetItems,
    val getItem: GetItem,
    val addItem: AddItem,
    val deleteItem: DeleteItem
)