package com.manikant.valo.ai.modelstore

import java.net.URL
import java.util.Locale

/**
 * The only hosts the model download talks to (#46, #47 network audit). Catalogue URLs are on
 * [DOWNLOAD_HOST]; Hugging Face answers them with a redirect to its file CDN under [CDN_DOMAIN]
 * (e.g. `us.aws.cdn.hf.co`), a signed URL that expires. Redirects are followed by hand and only to
 * these hosts, over HTTPS; anything else is refused before a connection is made.
 */
object ModelHosts {
    const val DOWNLOAD_HOST = "huggingface.co"

    /** Hugging Face's file CDN; its subdomains serve the LFS and Xet files the catalogue links to. */
    const val CDN_DOMAIN = "hf.co"

    fun isAllowedHost(host: String): Boolean {
        val name = host.lowercase(Locale.ROOT).trimEnd('.')
        return name == DOWNLOAD_HOST || name.endsWith(".$DOWNLOAD_HOST") || name.endsWith(".$CDN_DOMAIN")
    }

    /** HTTPS on the default port to an allowed host, with no user info in the URL. */
    fun isAllowed(url: URL): Boolean = url.protocol == "https" &&
        (url.port == -1 || url.port == HTTPS_PORT) &&
        url.userInfo == null &&
        isAllowedHost(url.host)

    private const val HTTPS_PORT = 443
}
