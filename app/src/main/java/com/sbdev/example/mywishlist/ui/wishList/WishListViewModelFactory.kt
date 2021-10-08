package com.sbdev.example.mywishlist.ui.wishList

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.sbdev.example.mywishlist.data.repositories.WishListRepositoryImpl

@Suppress("UNCHECKED_CAST")
class WishListViewModelFactory(private val repositoryImpl: WishListRepositoryImpl): ViewModelProvider.NewInstanceFactory() {

//    override fun <T : ViewModel?> create(modelClass: Class<T>): T {
////        return WishListViewModel(repositoryImpl) as T
//    }

}