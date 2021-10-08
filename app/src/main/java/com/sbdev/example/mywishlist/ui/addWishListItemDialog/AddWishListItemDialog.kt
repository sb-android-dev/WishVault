package com.sbdev.example.mywishlist.ui.addWishListItemDialog

import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.domain.model.CategoryItem
import com.sbdev.example.mywishlist.domain.model.WishListItem
import com.sbdev.example.mywishlist.databinding.DialogAddWishListItemBinding
import com.sbdev.example.mywishlist.utilities.CategorySpinnerAdapter
import io.github.ponnamkarthik.richlinkpreview.*

class AddWishListItemDialog : DialogFragment() {

    private lateinit var richPreview: RichPreview

    companion object {
        const val TAG = "add_wish_list_item_dialog"
    }

    lateinit var viewModel: AddWishListItemViewModel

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

            dialog!!.window?.setWindowAnimations(R.style.DialogAnimationBottom)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val binding = DialogAddWishListItemBinding.inflate(layoutInflater)

        viewModel = ViewModelProvider(requireActivity()).get(AddWishListItemViewModel::class.java)

        val adapter = CategorySpinnerAdapter(requireContext(), listOf())
        binding.spnCategory.adapter = adapter
        subscribeUi(adapter)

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

        richPreview = RichPreview(object: ResponseListener{
            override fun onData(metaData: MetaData?) {
                if (metaData != null) {
                    binding.mcvLinkPreview.mcvLinkPreview.visibility = View.VISIBLE
                    Log.d("AddWishListItem", "onData: favicon: ${metaData.favicon}")
                    if(metaData.favicon != null){
                        Glide.with(requireContext()).load(metaData.favicon)
                            .listener(object: RequestListener<Drawable>{
                                override fun onLoadFailed(
                                    e: GlideException?,
                                    model: Any?,
                                    target: Target<Drawable>?,
                                    isFirstResource: Boolean
                                ): Boolean {
                                    binding.mcvLinkPreview.ivPreviewFavicon.visibility = View.GONE
                                    return true
                                }

                                override fun onResourceReady(
                                    resource: Drawable?,
                                    model: Any?,
                                    target: Target<Drawable>?,
                                    dataSource: DataSource?,
                                    isFirstResource: Boolean
                                ): Boolean {
                                    return true
                                }

                            })
                            .into(binding.mcvLinkPreview.ivPreviewFavicon)
                        binding.mcvLinkPreview.ivPreviewFavicon.visibility = View.VISIBLE
                    } else {
                        binding.mcvLinkPreview.ivPreviewFavicon.visibility = View.GONE
                    }
                    Log.d("AddWishListItem", "onData: image: ${metaData.imageurl}")
                    if(metaData.imageurl != null) {
                        Glide.with(requireContext()).load(metaData.imageurl)
                            .listener(object: RequestListener<Drawable> {
                                override fun onLoadFailed(
                                    e: GlideException?,
                                    model: Any?,
                                    target: Target<Drawable>?,
                                    isFirstResource: Boolean
                                ): Boolean {
                                    binding.mcvLinkPreview.ivPreviewImage.visibility = View.GONE
                                    return true
                                }

                                override fun onResourceReady(
                                    resource: Drawable?,
                                    model: Any?,
                                    target: Target<Drawable>?,
                                    dataSource: DataSource?,
                                    isFirstResource: Boolean
                                ): Boolean {
                                    return true
                                }

                            })
                            .into(binding.mcvLinkPreview.ivPreviewImage)
                        binding.mcvLinkPreview.ivPreviewImage.visibility = View.VISIBLE
                    } else {
                        binding.mcvLinkPreview.ivPreviewImage.visibility = View.GONE
                    }
                    binding.mcvLinkPreview.tvPreviewWebsite.text = metaData.sitename
                    binding.mcvLinkPreview.tvPreviewTitle.text = metaData.title
                    binding.mcvLinkPreview.tvPreviewDescription.text = metaData.description
                }
            }

            override fun onError(e: java.lang.Exception?) {
                Log.e("AddWishListItem", "onError: " + e?.localizedMessage)
            }

        })

        binding.etItemLink.onFocusChangeListener =
            View.OnFocusChangeListener { _, isHaveFocus ->
                if (!isHaveFocus) {
                    if (binding.etItemLink.text.toString().isNotEmpty())
                        richPreview.getPreview(binding.etItemLink.text.toString())
                }
            }

        binding.btnAdd.setOnClickListener {
            val name = binding.etItemName.text.toString()
            val price = binding.etItemPrice.text.toString()
            val note = binding.etItemNote.text.toString()
            val link = binding.etItemLink.text.toString()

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

            val item = WishListItem(
                name = name,
                price = price.toDouble(),
                categoryId = viewModel.categoryId,
                note = note,
                link = link
            )
            viewModel.onEvent(AddWishListItemEvent.AddWishListItem(item))
//            listener.onAddButtonClicked(item)
            Handler(Looper.getMainLooper()).postDelayed(Runnable { dismiss() }, 500)
//            dismiss()
        }

        binding.btnCancel.setOnClickListener {
            dismiss()
        }

        return binding.root
    }

    private fun subscribeUi(adapter: CategorySpinnerAdapter){
        viewModel.categories.observe(this) { categories ->
            adapter.setList(categories)
        }
    }

}