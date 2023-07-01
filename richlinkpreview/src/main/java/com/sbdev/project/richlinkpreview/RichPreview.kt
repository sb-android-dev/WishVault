package com.sbdev.project.richlinkpreview

import android.webkit.URLUtil
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.select.Elements
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException

class RichPreview(
    val responseListener: ResponseListener
) {

    var metaData = MetaData()
    lateinit var url: String
    var userAgent: String? = null

    fun getPreview(url: String) {
        this.url = url
        metaData.originalUrl = url
        GetData().execute()
    }

    fun getPreview(url: String, userAgent: String) {
        this.userAgent = userAgent
        getPreview(url)
    }

    fun resolveURL(url: String, part: String): String {
        if(URLUtil.isValidUrl(part)) {
            return part
        } else {
            var baseUri: URI?
            try {
                baseUri = URI(url)
                baseUri = baseUri.resolve(part)
                return baseUri.toString()
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return ""
        }
    }

    inner class GetData: CoroutinesAsyncTask<Void, Void, Void?>("RichPreview") {

        override fun doInBackground(vararg params: Void?): Void? {
            val doc: Document?

            try {
                var connection = Jsoup.connect(url).timeout(30*1000)

                userAgent?.let {
                    if(it.isNotBlank()) {
                        connection = connection.userAgent(it)
                    }
                }
                doc = connection.get()

                val elements = doc.getElementsByTag("meta")

                var title = doc.select("meta[property=og:title]").attr("content")
                if(title.isBlank()) {
                    title = doc.title()
                }
                metaData.title = title

                var description = doc.select("meta[name=description]").attr("content")
                if(description.isBlank())
                    description = doc.select("meta[name=Description]").attr("content")
                if(description.isBlank())
                    description = doc.select("meta[property=og:description]").attr("content")
                if(description.isEmpty())
                    description = ""
                metaData.description = description

                val mediaTypes: Elements = doc.select("meta[name=medium]")
                val type: String = if (mediaTypes.size > 0) {
                    val media: String = mediaTypes.attr("content")
                    if (media == "image") "photo" else media
                } else {
                    doc.select("meta[property=og:type]").attr("content")
                }
                metaData.mediaType = type

                val imageElements = doc.select("meta[property=og:image]")
                if (imageElements.size > 0) {
                    val image = imageElements.attr("content")
                    if (image.isNotEmpty()) {
                        metaData.imageUrl = resolveURL(url, image)
                    }
                }

                if (metaData.imageUrl.isBlank()) {
                    val imageElement = doc.select("meta[name=og:image]")
                    if (imageElement.size > 0) {
                        val image = imageElement.attr("content")
                        if (image.isNotEmpty()) {
                            metaData.imageUrl = resolveURL(url, image)
                        }
                    }
                }

                if (metaData.imageUrl.isBlank()) {
                    var src = doc.select("link[rel=image_src]").attr("href")
                    if (src.isNotEmpty()) {
                        metaData.imageUrl = resolveURL(url, src)
                    } else {
                        src = doc.select("link[rel=apple-touch-icon]").attr("href")
                        if (src.isNotEmpty()) {
                            metaData.imageUrl = resolveURL(url, src)
                            metaData.favicon = resolveURL(url, src)
                        } else {
                            src = doc.select("link[rel=icon]").attr("href")
                            if (src.isNotEmpty()) {
                                metaData.imageUrl = resolveURL(url, src)
                                metaData.favicon = resolveURL(url, src)
                            }
                        }
                    }
                }

                var src = doc.select("link[rel=apple-touch-icon]").attr("href")
                if (src.isNotEmpty()) {
                    metaData.favicon = resolveURL(url, src)
                } else {
                    src = doc.select("link[rel=icon]").attr("href")
                    if (src.isNotEmpty()) {
                        metaData.favicon = resolveURL(url, src)
                    }
                }

                for (element in elements) {
                    if (element.hasAttr("property")) {
                        val strProperty = element.attr("property").trim()
                        if (strProperty == "og:url") {
                            metaData.url = element.attr("content")
                        }
                        if (strProperty == "og:site_name") {
                            metaData.siteName = element.attr("content")
                        }
                    }
                }

                if (metaData.url == "" || metaData.url.isEmpty()) {
                    var uri: URI? = null
                    try {
                        uri = URI(url)
                    } catch (e: URISyntaxException) {
                        e.printStackTrace()
                    }
                    if (uri == null) {
                        metaData.url = url
                    } else {
                        metaData.url = uri.host
                    }
                }
            } catch (e: IOException) {
                e.printStackTrace()
                responseListener.onError(Exception(
                        "No Html Received from " + url + " Check your Internet " + e.localizedMessage
                ))
            }

            return null
        }

        override fun onPostExecute(result: Void?) {
            super.onPostExecute(result)
            responseListener.onData(metaData)
        }
    }

}