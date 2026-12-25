package eu.kanade.tachiyomi.extension.fr.scanreader

import eu.kanade.tachiyomi.multisrc.scanreader.ScanReader as ScanReaderTheme

class ScanReader : ScanReaderTheme("Scan Reader", "https://scanreader.net", "fr") {

    // The site redirects the first page of its lists to the address without number.
    override val client = network.client.newBuilder()
        .addInterceptor { chain ->
            val request = chain.request()
            val url = request.url.toString()
            if ("/page/1/" !in url) return@addInterceptor chain.proceed(request)
            chain.proceed(request.newBuilder().url(url.replace("/page/1/", "/")).build())
        }
        .build()
}
