package com.sbdev.example.mywishlist.ui.wishList

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.sbdev.example.mywishlist.data.repositories.WishListRepository

@Suppress("UNCHECKED_CAST")
class WishListViewModelFactory(private val repository: WishListRepository): ViewModelProvider.NewInstanceFactory() {

    override fun <T : ViewModel?> create(modelClass: Class<T>): T {
        return WishListViewModel(repository) as T
    }

}