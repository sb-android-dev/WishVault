package com.sbdev.example.mywishlist.ui.addWishListItemDialog

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.sbdev.example.mywishlist.data.db.entities.CategoryItem
import com.sbdev.example.mywishlist.data.db.entities.WishListItem
import com.sbdev.example.mywishlist.databinding.DialogAddWishListItemBinding
import com.sbdev.example.mywishlist.ui.wishList.AddDialogListener
import com.sbdev.example.mywishlist.utilities.CategorySpinnerAdapter

class AddWishListItemDialog(
    private val categoryList: List<CategoryItem>,
    private val listener: AddDialogListener
) : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "add_wish_list_item_dialog"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val binding = DialogAddWishListItemBinding.inflate(layoutInflater)

        val viewModel = ViewModelProvider(this).get(AddWishListItemViewModel::class.java)

        val adapter = CategorySpinnerAdapter(requireContext(), categoryList)
        binding.spnCategory.adapter = adapter

        binding.spnCategory.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long
            ) {
                val category = parent!!.getItemAtPosition(position) as CategoryItem
                viewModel.categoryId = category.id ?: -1L
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {

            }
        }

        binding.btnAdd.setOnClickListener {
            val name = binding.etItemName.text.toString()
            val price = binding.etItemPrice.text.toString()
            val note = binding.etItemNote.text.toString()

            if (name.isEmpty() || price.isEmpty()) {
                if (name.isEmpty()) {
                    binding.tilItemName.isErrorEnabled = true
                    binding.tilItemName.error = "Please enter name!"
                }
                if (price.isEmpty()) {
                    binding.tilItemPrice.isErrorEnabled = true
                    binding.tilItemPrice.error = "Please enter price!"
                }

                return@setOnClickListener
            }

            val item = WishListItem(name, price.toDouble(), viewModel.categoryId, note)
            listener.onAddButtonClicked(item)
            dismiss()
        }

        binding.btnCancel.setOnClickListener {
            dismiss()
        }

        return binding.root
    }

}