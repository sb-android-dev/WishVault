package com.sbdev.example.mywishlist.ui.wishList

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Transformations
import androidx.lifecycle.ViewModel
import com.sbdev.example.mywishlist.data.db.entities.WishListItem
import com.sbdev.example.mywishlist.data.repositories.WishListRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WishListViewModel(private val repository: WishListRepository) : ViewModel() {

    val categories = repository.getCategoryList()

    val categoryIds = MutableLiveData<Array<Long>>(emptyArray())

    fun upsert(item: WishListItem) = CoroutineScope(Dispatchers.Main).launch {
        repository.upsert(item)
    }

    fun delete(item: WishListItem) = CoroutineScope(Dispatchers.Main).launch {
        repository.delete(item)
    }

    fun getFilteredWishList() = Transformations.switchMap(categoryIds) {
        if (it.isNotEmpty())
            repository.getFilteredWishList(it)
        else
            repository.getWishList()
    }

    fun getWishListItem(id: Int) = repository.getWishListItem(id)
}