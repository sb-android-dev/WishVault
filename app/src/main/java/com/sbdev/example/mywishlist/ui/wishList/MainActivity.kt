package com.sbdev.example.mywishlist.ui.wishList

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.data.db.entities.WishListItem
import com.sbdev.example.mywishlist.databinding.ActivityMainBinding
import com.sbdev.example.mywishlist.ui.addWishListItemDialog.AddWishListItemDialog
import com.sbdev.example.mywishlist.ui.filterItemDialog.FilterItemDialog
import com.sbdev.example.mywishlist.ui.wishListItemDetailDialog.WishListItemDetailDialog
import com.sbdev.example.mywishlist.utilities.SpaceItemDecoration
import com.sbdev.example.mywishlist.utilities.WishListItemAdapter
import com.sbdev.example.mywishlist.utilities.WishListItemListener
import org.kodein.di.KodeinAware
import org.kodein.di.android.closestKodein
import org.kodein.di.android.kodein
import org.kodein.di.generic.instance
import java.text.DecimalFormat

class MainActivity : AppCompatActivity(), KodeinAware {

    override val kodein by closestKodein()
    private val factory: WishListViewModelFactory by instance()

    companion object{
        const val TAG = "main_activity"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(R.style.Theme_MyWishList)
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val viewModel = ViewModelProvider(this, factory).get(WishListViewModel::class.java)

        val ribbonColors = arrayOf(
            R.color.pink, R.color.deep_purple, R.color.blue, R.color.cyan,
            R.color.green, R.color.lime, R.color.amber, R.color.deep_orange,
            R.color.brown
        )

        binding.rvWishList.setEmptyView(binding.clEmptyState)
        val adapter = WishListItemAdapter(this, object: WishListItemListener{
            override fun onClick(item: WishListItem) {
                val dialog = WishListItemDetailDialog(viewModel, item.id!!)
                dialog.show(supportFragmentManager, WishListItemDetailDialog.TAG)
            }

            override fun onRemove(item: WishListItem) {
                viewModel.delete(item)
            }

        }, ribbonColors)
        binding.rvWishList.layoutManager = LinearLayoutManager(this)
        binding.rvWishList.addItemDecoration(
            SpaceItemDecoration(
                this,
                R.dimen.item_bottom_offset,
                wantToShowFirstSpace = true,
                wantToShowLastSpace = true
            )
        )
        binding.rvWishList.adapter = adapter

        viewModel.getFilteredWishList().observe(this, {
            Log.e(TAG, "onCreate: filteredList -> " + it.size)
            adapter.addWishListItems(it)
            binding.tvTotalAmount.text = String.format(
                "\u20B9%s",
                DecimalFormat("##,##,##,###.##").format(adapter.getTotalAmount())
            )
        })

        viewModel.categories.observe(this, {
            Log.e(TAG, "onCreate: $it")
        })

        binding.fabAdd.setOnClickListener {
            if (viewModel.categories.value != null) {
                val dialog = AddWishListItemDialog(viewModel.categories.value!!,
                    object : AddDialogListener {
                        override fun onAddButtonClicked(item: WishListItem) {
                            viewModel.upsert(item)
                        }
                    })
                dialog.show(supportFragmentManager, AddWishListItemDialog.TAG)
            }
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
                adapter.filterBySearch(s.toString())
                binding.tvTotalAmount.text = String.format(
                    "\u20B9%s",
                    DecimalFormat("##,##,##,###.##").format(adapter.getTotalAmount())
                )
            }

        })

        binding.ivFilter.setOnClickListener {
            val dialog = FilterItemDialog(viewModel.categoryIds.value, object : FilterItemListener {
                override fun onApplyFilter(categoryIds: Array<Long>) {
                    viewModel.categoryIds.value = categoryIds
                    binding.etSearch.text?.clear()
                }

                override fun onClearFilter() {
                    viewModel.categoryIds.value = emptyArray()
                    binding.etSearch.text?.clear()
                }
            })
            dialog.show(supportFragmentManager, FilterItemDialog.TAG)
        }
    }

}