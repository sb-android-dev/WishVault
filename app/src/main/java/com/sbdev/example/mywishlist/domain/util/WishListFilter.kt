package com.sbdev.example.mywishlist.domain.util

data class WishListFilter(
    var searchText: String = "",
    var categoryIds: Array<Long> = emptyArray()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as WishListFilter

        if (searchText != other.searchText) return false
        if (!categoryIds.contentEquals(other.categoryIds)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = searchText.hashCode()
        result = 31 * result + categoryIds.contentHashCode()
        return result
    }
}