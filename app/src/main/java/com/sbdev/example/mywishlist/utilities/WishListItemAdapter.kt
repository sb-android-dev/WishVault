package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.util.Log
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory

class WishListItemAdapter(
    val context: Context,
    private val listener: WishListItemListener
) : ListAdapter<WishListItemWithCategory, WishListViewHolder>(WishListDiffCallback()) {

//    private val itemList: MutableList<WishListItemWithCategory> = ArrayList()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WishListViewHolder {
        Log.d("WishListAdapter", "onCreateViewHolder")
        return WishListViewHolder.from(parent)
    }

    override fun onBindViewHolder(holder: WishListViewHolder, position: Int) {
        Log.d("WishListAdapter", "onBindViewHolder")
        holder.bindView(getItem(position), listener)
    }

    fun getTotalAmount(): Double {
        var total = 0.0
        Log.d("WishListAdapter", "getTotalAmount: ${currentList.size}")
        for (item in currentList) {
            total += item.wishListItem.price
        }

        return total
    }

//    fun setList(items: List<WishListItemWithCategory>){
//        itemList.clear()
//        itemList.addAll(items)
//        notifyDataSetChanged()
//    }
//
//    override fun getItemCount(): Int {
//        return itemList.size
//    }

}

private class WishListDiffCallback : DiffUtil.ItemCallback<WishListItemWithCategory>() {
    override fun areItemsTheSame(
        oldItem: WishListItemWithCategory,
        newItem: WishListItemWithCategory
    ): Boolean {
        Log.d("WishListDiffCallback", "areItemsTheSame: oldItem -> $oldItem & newItem -> $newItem")
        return oldItem == newItem
    }

    override fun areContentsTheSame(
        oldItem: WishListItemWithCategory,
        newItem: WishListItemWithCategory
    ): Boolean {
        Log.d("WishListDiffCallback", "areContentsTheSame: oldItem -> $oldItem & newItem -> $newItem")
        return oldItem == newItem
    }

}