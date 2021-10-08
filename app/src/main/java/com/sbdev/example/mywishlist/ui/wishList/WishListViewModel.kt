package com.sbdev.example.mywishlist.ui.wishList

import androidx.lifecycle.*
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import com.sbdev.example.mywishlist.domain.use_case.WishListUseCases
import com.sbdev.example.mywishlist.domain.util.WishListFilter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@ExperimentalCoroutinesApi
@HiltViewModel
class WishListViewModel @Inject constructor(
    private val useCases: WishListUseCases
) : ViewModel() {

    val categoryIds = MutableStateFlow<Array<Long>>(emptyArray())
    val searchText = MutableStateFlow<String>("")

    val filterCriteria = MutableStateFlow<WishListFilter>(WishListFilter())

    private var recentlyDeletedItem: WishListItem? = null

//    val wishListItems: LiveData<List<WishListItemWithCategory>> = categoryIds.flatMapLatest {
//        useCases.getItems(it)
//    }.asLiveData()


    val wishListItems: LiveData<List<WishListItemWithCategory>> = filterCriteria.flatMapLatest {
        useCases.getItems(it)
    }.asLiveData()


//    init {
//        useCases.getItems(WishListFilter())
//    }

    fun onEvent(event: WishListEvent){
        when(event){
            is WishListEvent.DeleteWishItem -> {
                viewModelScope.launch {
                    useCases.deleteItem(event.item)
                    recentlyDeletedItem = event.item
                }
            }
            is WishListEvent.RestoreItem -> {
                viewModelScope.launch {
                    useCases.addItem(recentlyDeletedItem ?: return@launch)
                    recentlyDeletedItem = null
                }
            }
        }
    }

    suspend fun getWishListItem(id: Int): WishListItemWithCategory? = useCases.getItem(id)


//    private fun getItems(categoryIds: Array<Long>) {
//        getItemsJob?.cancel()
//        getItemsJob = useCases.getItems(categoryIds)
//            .launchIn(viewModelScope)
//    }
}

