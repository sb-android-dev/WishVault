package com.sbdev.example.mywishlist.ui.filterItemDialog

import androidx.lifecycle.LiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import com.sbdev.example.mywishlist.data.repositories.CategoryRepositoryImpl
import com.sbdev.example.mywishlist.data.repositories.WishListRepositoryImpl
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.use_case.CategoryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class FilterItemViewModel @Inject constructor(
    private val useCase: CategoryUseCase
) : ViewModel() {

    val categories: LiveData<List<CategoryItem>> = useCase.getCategories().asLiveData()

}