package com.eldoushy.tanzeel

/**
 * مانع إعلانات بسيط للمتصفح اللي جوه التطبيق.
 * مش بيمنع كل إعلان في الدنيا، بيمنع أشهر شبكات الإعلانات والتتبع بالاسم،
 * وده اللي بيشيل أغلب الإعلانات المزعجة من مواقع الفيديو.
 */
object AdBlock {

    /** لاحقات النطاقات اللي بتتحظر، من غير www. */
    private val HOSTS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "analytics.google.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "partner.googleadservices.com",
        "adnxs.com",
        "adsrvr.org",
        "rubiconproject.com",
        "pubmatic.com",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "scorecardresearch.com",
        "quantserve.com",
        "moatads.com",
        "adcolony.com",
        "applovin.com",
        "unityads.unity3d.com",
        "inmobi.com",
        "mopub.com",
        "smartadserver.com",
        "yieldmo.com",
        "sharethrough.com",
        "teads.tv",
        "spotxchange.com",
        "springserve.com",
        "tremorhub.com",
        "vidazoo.com",
        "aniview.com",
        "adform.net",
        "serving-sys.com",
        "flashtalking.com",
        "media.net",
        "popads.net",
        "propellerads.com",
        "onclickads.net",
        "adsterra.com",
        "hilltopads.net",
        "juicyads.com",
        "exoclick.com",
        "trafficjunky.com",
        "realsrv.com",
        "tsyndicate.com",
        "ad-delivery.net",
        "adskeeper.com",
        "mgid.com",
        "zedo.com",
        "advertising.com",
        "amazon-adsystem.com",
        "facebook.net/tr",
        "ads-twitter.com",
        "bat.bing.com",
        "analytics.tiktok.com"
    )

    /** أسماء مسارات مشهورة في ملفات الإعلانات. */
    private val PATHS = listOf(
        "/ads/", "/adserver/", "/advert/", "/banners/", "/popunder", "/prebid",
        "/gampad/", "/pagead/", "/adframe", "/ad.js", "/ads.js", "/ad-banner"
    )

    fun blocked(url: String): Boolean {
        val u = url.lowercase()
        if (u.startsWith("data:") || u.startsWith("blob:")) return false
        val host = try {
            java.net.URI(u).host ?: return false
        } catch (t: Throwable) {
            return false
        }
        for (h in HOSTS) {
            if (host == h || host.endsWith("." + h)) return true
        }
        for (p in PATHS) {
            if (u.contains(p)) return true
        }
        return false
    }
}
