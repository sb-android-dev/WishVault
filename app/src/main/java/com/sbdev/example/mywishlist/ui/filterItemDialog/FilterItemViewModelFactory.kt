package com.sbdev.example.mywishlist.ui.filterItemDialog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.sbdev.example.mywishlist.data.repositories.WishListRepository

@Suppress("UNCHECKED_CAST")
class FilterItemViewModelFactory(private val repository: WishListRepository): ViewModelProvider.NewInstanceFactory() {

    override fun <T : ViewModel?> create(modelClass: Class<T>): T {
        return FilterItemViewModel(repository) as T
    }

}