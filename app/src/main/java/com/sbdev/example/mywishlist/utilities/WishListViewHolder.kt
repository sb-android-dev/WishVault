package com.sbdev.example.mywishlist.utilities

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.databinding.RecyclerWishListItemBinding
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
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
        listener: WishListItemListener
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
        when (item.categoryItem.name) {
            "appliances" -> {
                r = R.drawable.ic_appliances
            }
            "beauty" -> {
                r = R.drawable.ic_beauty
            }
            "electronics" -> {
                r = R.drawable.ic_electronics
            }
            "fashion" -> {
                r = R.drawable.ic_fashion
            }
            "grocery" -> {
                r = R.drawable.ic_grocery
            }
            "home" -> {
                r = R.drawable.ic_home
            }
            "mobile" -> {
                r = R.drawable.ic_mobile
            }
            "sports" -> {
                r = R.drawable.ic_sports
            }
            "toys" -> {
                r = R.drawable.ic_toys
            }
        }
        binding.ivCategoryImage.setImageResource(r)

        binding.topRibbon.setBackgroundColor(item.categoryItem.color)
        binding.mcvWishListItem.setCardBackgroundColor(item.categoryItem.background)

        binding.ivRemove.setOnClickListener {
            listener.onRemove(item.wishListItem)
        }

        itemView.setOnClickListener{
            listener.onClick(item.wishListItem)
        }
    }
}