package com.sbdev.example.mywishlist.data.linkpreview

import com.sbdev.project.richlinkpreview.RichPreview
import javax.inject.Inject
import javax.inject.Singleton

data class LinkPreview(
    val title: String,
    val imageUrl: String,
    val siteName: String,
    val description: String,
)

@Singleton
class LinkPreviewFetcher @Inject constructor() {
    suspend fun fetch(url: String): LinkPreview? {
        val meta = RichPreview().getPreviewSuspend(url) ?: return null
        return LinkPreview(
            title = meta.title.trim(),
            imageUrl = meta.imageUrl.trim(),
            siteName = meta.siteName.trim(),
            description = meta.description.trim(),
        )
    }
}
