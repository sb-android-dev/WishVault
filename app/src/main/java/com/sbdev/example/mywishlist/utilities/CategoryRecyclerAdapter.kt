package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.CompoundButton
import androidx.recyclerview.widget.RecyclerView
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.data.db.entities.CategoryItem
import com.sbdev.example.mywishlist.databinding.RecyclerCategoryListBinding
import java.util.*

public class CategoryRecyclerAdapter(
    val context: Context,
    var categories: List<CategoryItem>
) : RecyclerView.Adapter<CategoryRecyclerAdapter.CategoryViewHolder>() {

    inner class CategoryViewHolder(private val binding: RecyclerCategoryListBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bindView(item: CategoryItem, position: Int) {
            binding.tvCategoryName.text = item.name.uppercase(Locale.ROOT)
            var r = 0
            when (item.name) {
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

            binding.cbSelect.isChecked = item.isSelected

            binding.cbSelect.setOnCheckedChangeListener(object :CompoundButton.OnCheckedChangeListener{
                override fun onCheckedChanged(
                    buttonView: CompoundButton?,
                    isChecked: Boolean
                ) {
                    item.isSelected = isChecked
                }
            })
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int
    ): CategoryViewHolder {
        val binding = RecyclerCategoryListBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return CategoryViewHolder(binding)
    }

    override fun onBindViewHolder(
        holder: CategoryViewHolder,
        position: Int
    ) {
        holder.bindView(categories[position], position)
    }

    override fun getItemCount(): Int = categories.size

    fun getSelectedIds(): Array<Long>{
        val selectedIds: MutableList<Long>  = mutableListOf()
        for(ci in categories){
            if(ci.isSelected)
                ci.id?.let { selectedIds.add(it) }
        }

        return selectedIds.toTypedArray()
    }
}