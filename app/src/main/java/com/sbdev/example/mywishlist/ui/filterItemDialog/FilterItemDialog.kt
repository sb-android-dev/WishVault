package com.sbdev.example.mywishlist.ui.filterItemDialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.databinding.DialogFilterItemBinding
import com.sbdev.example.mywishlist.ui.wishList.FilterItemListener
import com.sbdev.example.mywishlist.utilities.CategoryRecyclerAdapter
import com.sbdev.example.mywishlist.utilities.SpaceItemDecoration

class FilterItemDialog(
    private val categoryIds: Array<Long>?,
    private val listener: FilterItemListener
) : DialogFragment(){

    companion object {
        const val TAG = "filter_item_dialog"
    }

    private lateinit var viewModel: FilterItemViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.FullDialogStyle)
    }

    override fun onStart() {
        super.onStart()
        if (dialog == null)
            return
        else {
//            val width = ViewGroup.LayoutParams.MATCH_PARENT
//            val height = ViewGroup.LayoutParams.MATCH_PARENT
//            dialog!!.window!!.setLayout(width, height)

            dialog!!.window?.setWindowAnimations(R.style.DialogAnimationRight)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val binding = DialogFilterItemBinding.inflate(layoutInflater)

        viewModel = ViewModelProvider(requireActivity())[FilterItemViewModel::class.java]

        binding.ivClose.setOnClickListener {
            dismiss()
        }

        val adapter = CategoryRecyclerAdapter(requireContext(), listOf())
        binding.rvCategory.layoutManager = LinearLayoutManager(activity)
        binding.rvCategory.addItemDecoration(
            SpaceItemDecoration(
                requireActivity().baseContext,
                R.dimen._0dp,
                wantToShowFirstSpace = false,
                wantToShowLastSpace = false
            )
        )
        binding.rvCategory.adapter = adapter

        viewModel.categories.observe(this) {
            for (ci in it) {
                ci.isSelected = categoryIds!!.contains(ci.id)
            }
            adapter.categories = it
            adapter.notifyDataSetChanged()
        }

        binding.btnApply.setOnClickListener {
            listener.onApplyFilter(adapter.getSelectedIds())
            dismiss()
        }

        binding.btnClearAll.setOnClickListener {
            listener.onClearFilter()
            dismiss()
        }

        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
//        viewModel = ViewModelProvider(requireActivity()).get(FilterItemViewModel::class.java)
    }

}