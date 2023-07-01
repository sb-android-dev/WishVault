package com.sbdev.project.richlinkpreview

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.Spannable
import android.text.style.URLSpan
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.RelativeLayout
import com.sbdev.project.richlinkpreview.databinding.TelegramLinkLayoutBinding
import com.squareup.picasso.Picasso


class RichLinkViewTelegram(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
): RelativeLayout(context, attrs, defStyleAttr) {

    private lateinit var meta: MetaData

    private var mainUrl: String? = null

    private var isDefaultClick = false

    private var richLinkListener: RichLinkListener? = null

    fun initView(){
        val binding = TelegramLinkLayoutBinding.inflate(LayoutInflater.from(context))

        if (meta.imageUrl.isBlank()) {
            binding.richLinkImage.visibility = GONE
        } else {
            binding.richLinkImage.visibility = VISIBLE
            Picasso.get()
                .load(meta.imageUrl)
                .into(binding.richLinkImage)
        }

        binding.richLinkOriginalUrl.text = mainUrl
        removeUnderlines(binding.richLinkOriginalUrl.text as Spannable)

        if (meta.title.isBlank()) {
            binding.richLinkTitle.visibility = GONE
        } else {
            binding.richLinkTitle.visibility = VISIBLE
            binding.richLinkTitle.text = meta.title
        }
        if (meta.url.isBlank()) {
            binding.richLinkUrl.visibility = GONE
        } else {
            binding.richLinkUrl.visibility = VISIBLE
            binding.richLinkUrl.text = meta.url
        }
        if (meta.description.isBlank()) {
            binding.richLinkDesp.visibility = GONE
        } else {
            binding.richLinkDesp.visibility = VISIBLE
            binding.richLinkDesp.text = meta.description
        }


        binding.richLinkCard.setOnClickListener { view ->
            if (isDefaultClick) {
                richLinkClicked()
            } else {
                if (richLinkListener != null) {
                    richLinkListener?.onClicked(view, meta)
                } else {
                    richLinkClicked()
                }
            }
        }
    }

    private fun richLinkClicked(){
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(mainUrl))
        context.startActivity(intent)
    }

    fun setDefaultClickListener(isDefault: Boolean){
        this.isDefaultClick = isDefault
    }

    fun setClickListener(richLinkListener: RichLinkListener){
        this.richLinkListener = richLinkListener
    }

    fun findLinearLayoutChild(): LinearLayout? {
        return if (childCount > 0 && getChildAt(0) is LinearLayout) {
            getChildAt(0) as LinearLayout
        } else null
    }

    fun setLinkFromMeta(metaData: MetaData){
        meta = metaData
        initView()
    }

    fun setLink(url: String, viewListener: ViewListener) {
        mainUrl = url
        val richPreview = RichPreview(object: ResponseListener {
            override fun onData(metaData: MetaData) {
                meta = metaData
                if(meta.title.isNotBlank()) {
                    viewListener.onSuccess(true)
                }

                initView()
            }

            override fun onError(e: Exception) {
                viewListener.onError(e)
            }
        })

        richPreview.getPreview(url)
    }

    private fun removeUnderlines(p_Text: Spannable) {
        val spans = p_Text.getSpans(0, p_Text.length, URLSpan::class.java)
        for (span in spans) {
            val start = p_Text.getSpanStart(span)
            val end = p_Text.getSpanEnd(span)
            p_Text.removeSpan(span)
            val span1 = URLSpanNoUnderline(span.url)
            p_Text.setSpan(span1, start, end, 0)
        }
    }
}