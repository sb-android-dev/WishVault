package com.sbdev.example.mywishlist.ui.wishList

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.databinding.ActivityMainBinding
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.domain.util.WishListFilter
import com.sbdev.example.mywishlist.ui.addWishListItemDialog.AddWishListItemDialog
import com.sbdev.example.mywishlist.ui.filterItemDialog.FilterItemDialog
import com.sbdev.example.mywishlist.ui.wishListItemDetailDialog.WishListItemDetailDialog
import com.sbdev.example.mywishlist.utilities.SpaceItemDecoration
import com.sbdev.example.mywishlist.utilities.WishListItemAdapter
import com.sbdev.example.mywishlist.utilities.WishListItemListener
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.text.DecimalFormat

@AndroidEntryPoint
class MainActivity : AppCompatActivity(){

    companion object{
        const val TAG = "main_activity"
    }

    private lateinit var viewModel: WishListViewModel
    private lateinit var binding: ActivityMainBinding

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(R.style.Theme_MyWishList)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        viewModel = ViewModelProvider(this)[WishListViewModel::class.java]

        binding.rvWishList.setEmptyView(binding.clEmptyState)
        binding.rvWishList.layoutManager = LinearLayoutManager(this)
        val adapter = WishListItemAdapter(this, object: WishListItemListener {
            override fun onClick(item: WishListItem) {
                val dialog = WishListItemDetailDialog(viewModel, item.id!!)
                dialog.show(supportFragmentManager, WishListItemDetailDialog.TAG)
            }

            override fun onRemove(item: WishListItem) {
                viewModel.onEvent(WishListEvent.DeleteWishItem(item))
                Snackbar.make(binding.fabAdd, "Item deleted", Snackbar.LENGTH_SHORT)
                    .setAnchorView(binding.fabAdd)
                    .setAction("Undo") {
                        viewModel.onEvent(WishListEvent.RestoreItem)
                    }
                    .show()
            }

        })
        binding.rvWishList.addItemDecoration(
            SpaceItemDecoration(
                this,
                R.dimen.item_bottom_offset,
                wantToShowFirstSpace = true,
                wantToShowLastSpace = true
            )
        )
        binding.rvWishList.adapter = adapter
        subscribeUi(adapter)

        binding.fabAdd.setOnClickListener {
//            if (viewModel.categories.value != null) {
                val dialog = AddWishListItemDialog()
                dialog.show(supportFragmentManager, AddWishListItemDialog.TAG)
//            }
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) {
            }

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int
            ) {

            }

            override fun afterTextChanged(s: Editable?) {
                viewModel.filterCriteria.value = WishListFilter(s.toString(), emptyArray())
//                adapter.filterBySearch(s.toString())
//                binding.tvTotalAmount.text = String.format(
//                    "\u20B9%s",
//                    DecimalFormat("##,##,##,###.##").format(adapter.getTotalAmount())
//                )
            }

        })

        binding.ivFilter.setOnClickListener {
            val dialog = FilterItemDialog(viewModel.filterCriteria.value.categoryIds, object : FilterItemListener {
                override fun onApplyFilter(categoryIds: Array<Long>) {
                    binding.etSearch.text?.clear()
                    viewModel.filterCriteria.value = WishListFilter(binding.etSearch.text.toString(), categoryIds)
                }

                override fun onClearFilter() {
                    binding.etSearch.text?.clear()
                    viewModel.filterCriteria.value = WishListFilter(binding.etSearch.text.toString(), emptyArray())
                }
            })
            dialog.show(supportFragmentManager, FilterItemDialog.TAG)
        }
    }

    private fun subscribeUi(adapter: WishListItemAdapter){
        viewModel.wishListItems.observe(this) { wishList ->
            Log.d(TAG, "subscribeUi: ${wishList.size}")

            adapter.submitList(wishList, Runnable {
                binding.rvWishList.invalidateItemDecorations()
                binding.tvTotalAmount.text = String.format(
                    "\u20B9%s",
                    DecimalFormat("##,##,##,###.##").format(adapter.getTotalAmount())
                )
            })
        }
    }

}