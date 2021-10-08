package com.sbdev.example.mywishlist.ui.filterItemDialog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.sbdev.example.mywishlist.data.repositories.CategoryRepositoryImpl
import com.sbdev.example.mywishlist.data.repositories.WishListRepositoryImpl

@Suppress("UNCHECKED_CAST")
class FilterItemViewModelFactory(private val repositoryImpl: CategoryRepositoryImpl): ViewModelProvider.NewInstanceFactory() {

//    override fun <T : ViewModel?> create(modelClass: Class<T>): T {
//        return FilterItemViewModel(repositoryImpl) as T
//    }

}