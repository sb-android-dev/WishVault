package com.sbdev.example.mywishlist.ui.wishList

interface FilterItemListener {

    fun onApplyFilter(categoryIds: Array<Long>)

    fun onClearFilter()

}