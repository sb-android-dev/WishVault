package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.sbdev.example.mywishlist.data.db.WishListItemWithCategory
import com.sbdev.example.mywishlist.ui.wishList.WishListViewModel
import java.util.*
import kotlin.collections.ArrayList

class WishListItemAdapter(
    val context: Context,
    private val viewModel: WishListViewModel,
    private val ribbonColor: Array<Int>
) : RecyclerView.Adapter<WishListViewHolder>() {

    private var items: List<WishListItemWithCategory> = ArrayList()
    private var filteredItems: MutableList<WishListItemWithCategory> = mutableListOf()

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): WishListViewHolder {
        return WishListViewHolder.from(parent)
    }

    override fun onBindViewHolder(
        holder: WishListViewHolder,
        position: Int
    ) {
        holder.bindView(filteredItems[position], position, context, viewModel, ribbonColor)
    }

    override fun getItemCount(): Int = filteredItems.size

    fun addWishListItems(wishList: List<WishListItemWithCategory>){
        items = wishList
        filterBySearch()
    }

    fun getTotalAmount() : Double{
        var total = 0.0
        for(item in filteredItems){
            total += item.wishListItem.price
        }

        return total
    }

    fun filterBySearch(searchQuery: String = "") {
        filteredItems.clear()
        if(searchQuery.isEmpty()) {
            filteredItems.addAll(items)
        } else {
            filteredItems.addAll(items.filter {
                it.wishListItem.name.lowercase(Locale.ROOT).contains(searchQuery.lowercase(Locale.ROOT))
            })
        }
        notifyDataSetChanged()
    }
}