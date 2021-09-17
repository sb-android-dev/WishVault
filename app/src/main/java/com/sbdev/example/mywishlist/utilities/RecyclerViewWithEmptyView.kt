package com.sbdev.example.stockmanager.utilities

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
    }

    override fun setAdapter(adapter: Adapter<*>?) {
        super.setAdapter(adapter)

        adapter?.registerAdapterDataObserver(emptyObserver)

        emptyObserver.onChanged()
    }

    public fun setEmptyView(emptyView: View) {
        this.emptyView = emptyView
    }

}