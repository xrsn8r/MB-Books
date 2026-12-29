package app.materialbox.books.details

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Asks Google for covers the one way that gives a sharp one of every book. Other sizes are often missing, and then it
 * answers with a picture that says "image not available", or with a page of the book, as if that were the cover.
 * When there's really no cover, the app draws its own.
 */
class Covers(private val google: (HttpUrl) -> Boolean = { it.host.startsWith("books.google.") && it.encodedPath == "/books/content" }) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request(); if (!google(request.url)) return chain.proceed(request)
        val r = chain.proceed(request.newBuilder().url(request.url.newBuilder().setQueryParameter("zoom", "1").setQueryParameter("fife", "w640").build()).build())
        // Only the picture without a cover is this small.
        val empty = r.isSuccessful && r.header("Content-Type")?.startsWith("image/png") == true && r.body.contentLength() in 0..1_500L
        return if (empty) r.newBuilder().code(404).message("No cover").build() else r
    }
}
