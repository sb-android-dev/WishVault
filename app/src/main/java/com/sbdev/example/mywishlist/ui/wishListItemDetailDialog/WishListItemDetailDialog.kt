package com.sbdev.example.mywishlist.ui.wishListItemDetailDialog

import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.sbdev.example.mywishlist.R
import com.sbdev.example.mywishlist.domain.model.WishListItemWithCategory
import com.sbdev.example.mywishlist.databinding.DialogWishListItemDetailBinding
import com.sbdev.example.mywishlist.ui.wishList.WishListEvent
import com.sbdev.example.mywishlist.ui.wishList.WishListViewModel
import io.github.ponnamkarthik.richlinkpreview.MetaData
import io.github.ponnamkarthik.richlinkpreview.ResponseListener
import io.github.ponnamkarthik.richlinkpreview.RichPreview
import kotlinx.coroutines.runBlocking
import java.text.DecimalFormat


class WishListItemDetailDialog(private val viewModel: WishListViewModel, private val itemId: Int) :
    DialogFragment() {

    private lateinit var richPreview: RichPreview

    private lateinit var item: WishListItemWithCategory

    companion object {
        const val TAG = "wish_list_item_detail_dialog"
    }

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
        val binding = DialogWishListItemDetailBinding.inflate(layoutInflater)

        runBlocking {
            val wishListItemWithCategory = viewModel.getWishListItem(itemId)
            item = wishListItemWithCategory!!
            binding.etItemName.setText(item.wishListItem.name)
            binding.etItemPrice.setText(
                String.format(
                    "\u20B9%s",
                    DecimalFormat("##,##,##,###.##").format(item.wishListItem.price)
                )
            )
            binding.etItemCategory.setText(item.categoryItem.name.uppercase())
            binding.etItemLink.setText(item.wishListItem.link)
            binding.etItemNote.setText(item.wishListItem.note)

            if (item.wishListItem.link.isNotEmpty())
                richPreview.getPreview(item.wishListItem.link)
        }
//        viewModel.getWishListItem(itemId).observe(requireActivity(), {
//            item = it
//            binding.etItemName.setText(item.wishListItem.name)
//            binding.etItemPrice.setText(
//                String.format(
//                    "\u20B9%s",
//                    DecimalFormat("##,##,##,###.##").format(item.wishListItem.price)
//                )
//            )
//            binding.etItemCategory.setText(item.categoryItem.name)
//            binding.etItemLink.setText(item.wishListItem.link)
//            binding.etItemNote.setText(item.wishListItem.note)
//
//            if (item.wishListItem.link.isNotEmpty())
//                richPreview.getPreview(item.wishListItem.link)
//        })

        richPreview = RichPreview(object : ResponseListener {
            override fun onData(metaData: MetaData?) {
                if (metaData != null) {
                    binding.mcvLinkPreview.mcvLinkPreview.visibility = View.VISIBLE
                    Log.d("WishListItemDetail", "onData: favicon: ${metaData.favicon}")
                    if (metaData.favicon != null) {
                        Glide.with(requireContext()).load(metaData.favicon)
                            .listener(object : RequestListener<Drawable> {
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
                    if (metaData.imageurl != null) {
                        Glide.with(requireContext()).load(metaData.imageurl)
                            .listener(object : RequestListener<Drawable> {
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
                Log.e("WishListItemDetail", "onError: " + e?.localizedMessage)
            }

        })



        binding.btnBought.setOnClickListener {
            viewModel.onEvent(WishListEvent.DeleteWishItem(item.wishListItem))
            dismiss()
        }

        binding.ivClose.setOnClickListener {
            dismiss()
        }

        return binding.root
    }

}