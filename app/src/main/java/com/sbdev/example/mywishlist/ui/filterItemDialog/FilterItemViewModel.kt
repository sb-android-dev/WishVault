package com.sbdev.example.mywishlist.ui.filterItemDialog

import androidx.lifecycle.ViewModel
import com.sbdev.example.mywishlist.data.repositories.WishListRepository

class FilterItemViewModel(private val repository: WishListRepository): ViewModel() {

    val categories = repository.getCategoryList()

}