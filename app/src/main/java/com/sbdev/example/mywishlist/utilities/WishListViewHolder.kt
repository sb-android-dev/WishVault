package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.data.db.WishListItemWithCategory
import com.sbdev.example.mywishlist.databinding.RecyclerWishListItemBinding
import com.sbdev.example.mywishlist.ui.wishList.WishListViewModel
import java.text.DecimalFormat

class WishListViewHolder(private val binding: RecyclerWishListItemBinding) :
    RecyclerView.ViewHolder(binding.root){

    companion object{
        fun from(parent: ViewGroup): WishListViewHolder {
            val layoutInflater = LayoutInflater.from(parent.context)
            val binding = RecyclerWishListItemBinding.inflate(layoutInflater, parent, false)

            return WishListViewHolder(binding)
        }
    }

    fun bindView(
        item: WishListItemWithCategory,
        position: Int,
        context: Context,
        viewModel: WishListViewModel,
        ribbonColor: Array<Int>
    ){
        binding.tvItemName.text = item.wishListItem.name
        binding.tvItemPrice.text = String.format("\u20B9%s",
            DecimalFormat("##,##,##,###.##").format(item.wishListItem.price))
        if(item.wishListItem.note.isNotEmpty()) {
            binding.tvItemNote.text = item.wishListItem.note
            binding.tvItemNote.visibility = View.VISIBLE
        } else {
            binding.tvItemNote.visibility = View.GONE
        }

        var r = 0
        var c = 0
        when (item.categoryItem.name) {
            "appliances" -> {
                r = R.drawable.ic_appliances
                c = 0
            }
            "beauty" -> {
                r = R.drawable.ic_beauty
                c = 1
            }
            "electronics" -> {
                r = R.drawable.ic_electronics
                c = 2
            }
            "fashion" -> {
                r = R.drawable.ic_fashion
                c = 3
            }
            "grocery" -> {
                r = R.drawable.ic_grocery
                c = 4
            }
            "home" -> {
                r = R.drawable.ic_home
                c = 5
            }
            "mobile" -> {
                r = R.drawable.ic_mobile
                c = 6
            }
            "sports" -> {
                r = R.drawable.ic_sports
                c = 7
            }
            "toys" -> {
                r = R.drawable.ic_toys
                c = 8
            }
        }
        binding.ivCategoryImage.setImageResource(r)

//                binding.tvItemPrice.setBackgroundColor(ContextCompat.getColor(context, ribbonColor[position%7]))
//                binding.startRibbon.setBackgroundColor(ContextCompat.getColor(context, ribbonColor[position%7]))
        binding.topRibbon.setBackgroundColor(ContextCompat.getColor(context, ribbonColor[c]))
//                binding.bottomRibbon.setBackgroundColor(ContextCompat.getColor(context, ribbonColor[position%7]))

        binding.ivRemove.setOnClickListener {
            viewModel.delete(item.wishListItem)
        }
    }
}