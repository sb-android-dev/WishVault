package com.sbdev.example.mywishlist.ui.addWishListItemDialog

import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.use_case.CategoryUseCase
import com.sbdev.example.mywishlist.domain.use_case.WishListUseCases
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AddWishListItemViewModel @Inject constructor(
    private val wishListUseCases: WishListUseCases,
    private val categoryUseCases: CategoryUseCase
): ViewModel() {

    var categoryId: Long = 0L

    private var recentlyDeletedItem: WishListItem? = null

    val categories: LiveData<List<CategoryItem>> = categoryUseCases.getCategories().asLiveData()

    fun onEvent(event: AddWishListItemEvent){
        when(event){
            is AddWishListItemEvent.AddWishListItem -> {
                viewModelScope.launch {
                    wishListUseCases.addItem(event.item)
                }
            }
            is AddWishListItemEvent.DeleteWishListItem -> {
                viewModelScope.launch {
                    wishListUseCases.deleteItem(event.item)
                }
            }
            is AddWishListItemEvent.RestoreItem -> {
                viewModelScope.launch {
                    wishListUseCases.addItem(recentlyDeletedItem ?: return@launch)
                    recentlyDeletedItem = null
                }
            }
        }
    }
}