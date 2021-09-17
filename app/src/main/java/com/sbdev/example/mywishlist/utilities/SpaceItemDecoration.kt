package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.graphics.Rect
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.sbdev.example.mywishlist.R

class SpaceItemDecoration(
    context: Context,
    bottomOffset: Int,
    private val wantToShowFirstSpace: Boolean,
    private val wantToShowLastSpace: Boolean
) : RecyclerView.ItemDecoration() {

    private val decorationHeight = context.resources.getDimensionPixelSize(bottomOffset)
    private val lastDecorationHeight =
        context.resources.getDimensionPixelSize(R.dimen.recycler_bottom_offset)
    private val firstDecorationHeight =
        context.resources.getDimensionPixelSize(R.dimen.recycler_top_offset)

    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State
    ) {
        super.getItemOffsets(outRect, view, parent, state)

        val itemPosition: Int = parent.getChildAdapterPosition(view)
        val totalCount: Int = parent.adapter?.itemCount ?: 0

        if (itemPosition in 0 until totalCount) {
            if (itemPosition == 0) {
                if (wantToShowFirstSpace) outRect.top = firstDecorationHeight
                else outRect.top = decorationHeight
                outRect.bottom = decorationHeight
            } else if (itemPosition == totalCount - 1) {
                outRect.top = decorationHeight
                if (wantToShowLastSpace) outRect.bottom = lastDecorationHeight
                else outRect.bottom = decorationHeight
            } else {
                outRect.top = decorationHeight
                outRect.bottom = decorationHeight
            }
        }
    }

}