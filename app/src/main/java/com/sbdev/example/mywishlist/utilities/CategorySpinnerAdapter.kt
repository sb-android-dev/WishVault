package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.data.db.entities.CategoryItem

class CategorySpinnerAdapter(
    c: Context,
    private var categories: List<CategoryItem>
) : BaseAdapter() {

    private val inflater: LayoutInflater =
        c.getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater

    override fun getCount(): Int = categories.size

    override fun getItem(position: Int): CategoryItem = categories[position]

    override fun getItemId(position: Int): Long = categories[position].id!!

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view: View
        val viewHolder: CategoryViewHolder
        val category = getItem(position)

        if (category.id != -1L) {
            if (convertView == null || convertView.tag !is CategoryViewHolder) {
                view = inflater.inflate(R.layout.spinner_category_list, parent, false)
                viewHolder = CategoryViewHolder(view)
                view?.tag = viewHolder
            } else {
                view = convertView
                viewHolder = view.tag as CategoryViewHolder
            }
            viewHolder.categoryName.text = category.name
            var r = 0
            when (category.name) {
                "appliances" -> r = R.drawable.ic_appliances
                "beauty" -> r = R.drawable.ic_beauty
                "electronics" -> r = R.drawable.ic_electronics
                "fashion" -> r = R.drawable.ic_fashion
                "grocery" -> r = R.drawable.ic_grocery
                "home" -> r = R.drawable.ic_home
                "mobile" -> r = R.drawable.ic_mobile
                "sports" -> r = R.drawable.ic_sports
                "toys" -> r = R.drawable.ic_toys
            }
            viewHolder.categoryImage.setImageResource(r)
        } else {
            view = inflater.inflate(R.layout.spinner_category_list, parent, false)
        }

        return view
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view: View
        val viewHolder: CategoryViewHolder
        val category = getItem(position)

        if (category.id != -1L) {
            if (convertView == null || convertView.tag !is CategoryViewHolder) {
                view = inflater.inflate(R.layout.spinner_category_list, parent, false)
                viewHolder = CategoryViewHolder(view)
                view?.tag = viewHolder
            } else {
                view = convertView
                viewHolder = view.tag as CategoryViewHolder
            }

            viewHolder.categoryName.text = category.name
            var r = 0
            when (category.name) {
                "appliances" -> r = R.drawable.ic_appliances
                "beauty" -> r = R.drawable.ic_beauty
                "electronics" -> r = R.drawable.ic_electronics
                "fashion" -> r = R.drawable.ic_fashion
                "grocery" -> r = R.drawable.ic_grocery
                "home" -> r = R.drawable.ic_home
                "mobile" -> r = R.drawable.ic_mobile
                "sports" -> r = R.drawable.ic_sports
                "toys" -> r = R.drawable.ic_toys
            }
            viewHolder.categoryImage.setImageResource(r)
        } else {
            view = inflater.inflate(R.layout.spinner_category_list, parent, false)
//            viewHolder = BatchDropDownViewHolder(view)
        }

        return view
    }

    fun setList(batchList: List<CategoryItem>) {
        categories = batchList
        notifyDataSetChanged()
    }

    fun getBatchPosition(categoryId: Long): Int {
        for (i in categories.indices) {
            if (categories[i].id == categoryId) {
                return i
            }
        }
        return -1
    }

    private class CategoryViewHolder(row: View?) {
        val categoryName: TextView
        val categoryImage: ImageView

        init {
            categoryName = row?.findViewById(R.id.tvCategoryName) as TextView
            categoryImage = row.findViewById(R.id.ivCategoryImage) as ImageView
        }
    }
}