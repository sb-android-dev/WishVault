package com.sbdev.example.mywishlist.utilities

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.RecyclerView

class RecyclerViewWithEmptyView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : RecyclerView(context, attrs, defStyle) {

    private lateinit var emptyView: View

    private val emptyObserver: AdapterDataObserver = object : AdapterDataObserver() {
        override fun onChanged() {
            val adapter = adapter
            if (adapter != null) {
                if (adapter.itemCount == 0) {
                    emptyView.visibility = VISIBLE
                    this@RecyclerViewWithEmptyView.visibility = GONE
                } else {
                    emptyView.visibility = GONE
                    this@RecyclerViewWithEmptyView.visibility = VISIBLE
                }
            }
        }

        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) {
            val adapter = adapter
            if (adapter != null) {
                if (adapter.itemCount == 0) {
                    emptyView.visibility = VISIBLE
                    this@RecyclerViewWithEmptyView.visibility = GONE
                } else {
                    emptyView.visibility = GONE
                    this@RecyclerViewWithEmptyView.visibility = VISIBLE
                }
            }
        }

        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
            val adapter = adapter
            if (adapter != null) {
                if (adapter.itemCount == 0) {
                    emptyView.visibility = VISIBLE
                    this@RecyclerViewWithEmptyView.visibility = GONE
                } else {
                    emptyView.visibility = GONE
                    this@RecyclerViewWithEmptyView.visibility = VISIBLE
                }
            }
        }

        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
            val adapter = adapter
            if (adapter != null) {
                if (adapter.itemCount == 0) {
                    emptyView.visibility = VISIBLE
                    this@RecyclerViewWithEmptyView.visibility = GONE
                } else {
                    emptyView.visibility = GONE
                    this@RecyclerViewWithEmptyView.visibility = VISIBLE
                }
            }
        }

        override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) {
            val adapter = adapter
            if (adapter != null) {
                if (adapter.itemCount == 0) {
                    emptyView.visibility = VISIBLE
                    this@RecyclerViewWithEmptyView.visibility = GONE
                } else {
                    emptyView.visibility = GONE
                    this@RecyclerViewWithEmptyView.visibility = VISIBLE
                }
            }
        }

        override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
            val adapter = adapter
            if (adapter != null) {
                if (adapter.itemCount == 0) {
                    emptyView.visibility = VISIBLE
                    this@RecyclerViewWithEmptyView.visibility = GONE
                } else {
                    emptyView.visibility = GONE
                    this@RecyclerViewWithEmptyView.visibility = VISIBLE
                }
            }
        }
    }

    override fun setAdapter(adapter: Adapter<*>?) {
        super.setAdapter(adapter)

        adapter?.registerAdapterDataObserver(emptyObserver)

        emptyObserver.onChanged()
    }

    fun setEmptyView(emptyView: View) {
        this.emptyView = emptyView
    }

}