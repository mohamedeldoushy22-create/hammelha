package com.eldoushy.tanzeel

/**
 * فلتر المتصفح اللي جوه التطبيق. تلات طبقات، كلها شغالة من غير أي مفتاح في الواجهة:
 *
 * 1. البحث الآمن: أي بحث بيتعمل من التطبيق بيروح بفلتر المحرك مفعّل، وأي تنقّل
 *    لصفحة نتايج في محرك معروف بيتأكد إن الفلتر لسه موجود، ولو اتشال بيترجع.
 * 2. قايمة مواقع محجوبة: أسماء نطاقات حقيقية من قايمة عامة، مدمجة في التطبيق،
 *    وبتتفحص على كل تنقّل وعلى كل تحويل. القايمة تقدر تتحدّث من ملف بعيد بنفس
 *    طريقة الأذكار، والنسخة المدمجة هي البديل لما مفيش نت.
 * 3. فلتر الكلام: كلمات صريحة عربي وإنجليزي بتترفض قبل ما أي طلب يطلع.
 *
 * الحد الحقيقي: ده بيمنع اللي بيمر من المتصفح ده بس. أي تطبيق تاني على التليفون،
 * أو متصفح تاني، مش بيمر من هنا.
 */
object SafeWeb {

    /** نسخة القايمة المدمجة. بتزيد لما تتحدث. */
    const val BUNDLED_VERSION = 1

    /**
     * ملف القايمة البعيد، بنفس فكرة ملف الأذكار: فاضي معناها بنشتغل على المدمج بس.
     * الشكل: {"version":2,"domains":["a.com","b.com"]}
     */
    const val REMOTE_URL = ""

    private const val CACHE_FILE = "block.json"
    private const val ASSET = "block/porn-domains.txt"

    // ------------------------------------------------------------------ البحث الآمن

    /** بحث جوجل بالفلتر مفعّل، ومش بيقبل يتشال من الرابط. */
    fun searchUrl(q: String): String =
        "https://www.google.com/search?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&safe=active&pws=0"

    /**
     * لو اللينك صفحة نتايج في محرك معروف والفلتر مش موجود، بيرجّع لينك مفلتر.
     * بيرجّع null لو مفيش حاجة تتغير.
     */
    fun enforceSearch(url: String): String? {
        val u = try {
            android.net.Uri.parse(url)
        } catch (t: Throwable) {
            return null
        }
        val host = u.host?.lowercase() ?: return null
        val path = u.path ?: ""
        val need: Pair<String, String> = when {
            host.contains("google.") && path.startsWith("/search") -> "safe" to "active"
            (host == "bing.com" || host.endsWith(".bing.com")) && path.startsWith("/search") -> "adlt" to "strict"
            (host == "duckduckgo.com" || host.endsWith(".duckduckgo.com")) -> "kp" to "1"
            else -> return null
        }
        if (u.getQueryParameter(need.first) == need.second) return null
        val b = u.buildUpon().clearQuery()
        for (k in u.queryParameterNames) {
            if (k == need.first) continue
            for (v in u.getQueryParameters(k)) b.appendQueryParameter(k, v)
        }
        b.appendQueryParameter(need.first, need.second)
        return b.build().toString()
    }

    // ------------------------------------------------------------------ فلتر الكلام

    /**
     * كلمات صريحة، عربي وإنجليزي. بتتقارن بعد توحيد الحروف وشيل التشكيل،
     * وكلمة كاملة مش جزء من كلمة، عشان «essex» ما تبقاش «sex».
     */
    private val TERMS = listOf(
        // إنجليزي
        "porn", "porno", "pornography", "xxx", "xnxx", "xvideos", "xhamster", "redtube",
        "youporn", "onlyfans", "nsfw", "hentai", "milf", "bdsm", "camgirl", "camsex",
        "sex", "sexy", "sexo", "sexcam", "sexchat", "sexvideo", "sexvideos", "nudes", "nude", "naked",
        "explicit", "erotic", "erotica", "stripper", "escort", "orgasm", "masturbation",
        "masturbate", "blowjob", "handjob", "anal", "creampie", "cumshot", "gangbang",
        "threesome", "incest", "bestiality", "fetish", "dildo", "vibrator", "sexting",
        // عربي
        "سكس", "سيكس", "اباحي", "اباحيه", "اباحية", "عاري", "عاريه", "عريان", "عريانه",
        "جنس", "جنسي", "جنسيه", "شهواني", "شهوانيه",
        "افلام للكبار", "مقاطع للكبار", "شرموط", "شرموطه", "عاهر", "عاهره",
        "دعاره", "بغاء", "شهوه", "لذة جنسيه", "متعه جنسيه", "سحاق", "لواط",
        // بصيغة التعريف، عشان «السكس» تتحجب زي «سكس»، من غير ما نشيل «ال» من كل الكلام
        // (شيلها بيخلي «الجنسية» تتحجب، ودي كلمة عادية)
        "السكس", "الاباحي", "الاباحيه", "العاري", "العاريه", "الشرموط", "الشرموطه",
        "العاهر", "العاهره", "الدعاره", "الشهواني", "الشهوانيه"
    )

    fun badQuery(q: String): Boolean {
        val n = normalize(q)
        if (n.isBlank()) return false
        for (t in TERMS) {
            if (n.contains(" " + normalizeTerm(t) + " ")) return true
        }
        return false
    }

    private fun normalizeTerm(t: String): String = normalize(t).trim()

    private fun normalize(s: String): String {
        var x = s.lowercase()
        x = x.replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
        x = x.replace(Regex("[\\u0623\\u0625\\u0622\\u0671]"), "ا")
        x = x.replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
        x = x.replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        return " " + x.trim() + " "
    }

    // ------------------------------------------------------------------ قايمة المواقع

    private var data: String? = null
    private val cache = HashMap<String, Boolean>()

    /** القايمة كلها نص واحد بفاصل سطر، بيتقري مرة واحدة ويفضل في الذاكرة. */
    @Synchronized
    private fun list(ctx: android.content.Context): String {
        data?.let { return it }
        val body = readCache(ctx) ?: readAsset(ctx)
        val s = "\n" + body.trim().trim('\n') + "\n"
        data = s
        return s
    }

    private fun readAsset(ctx: android.content.Context): String = try {
        ctx.assets.open(ASSET).bufferedReader().use { it.readText() }
    } catch (t: Throwable) {
        ""
    }

    private fun readCache(ctx: android.content.Context): String? = try {
        val f = java.io.File(ctx.filesDir, CACHE_FILE)
        if (!f.exists()) null else parse(f.readText())
    } catch (t: Throwable) {
        null
    }

    private fun parse(raw: String): String? {
        return try {
            val o = org.json.JSONObject(raw)
            if (o.optInt("version", 0) <= BUNDLED_VERSION) {
                null
            } else {
                val arr = o.optJSONArray("domains")
                if (arr == null) {
                    null
                } else {
                    val sb = StringBuilder()
                    for (i in 0 until arr.length()) {
                        val d = arr.optString(i).trim().lowercase()
                        if (d.isNotEmpty() && d.contains('.')) sb.append(d).append('\n')
                    }
                    if (sb.isEmpty()) null else sb.toString()
                }
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** بيتأكد إن النطاق ده أو أي أب ليه في القايمة. */
    fun blocked(ctx: android.content.Context, host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h.isEmpty() || !h.contains('.')) return false
        cache[h]?.let { return it }
        val d = list(ctx)
        var cur = h
        var res = false
        while (true) {
            if (d.contains("\n" + cur + "\n")) {
                res = true
                break
            }
            val dot = cur.indexOf('.')
            if (dot < 0) break
            cur = cur.substring(dot + 1)
            if (!cur.contains('.')) break
        }
        if (cache.size > 900) cache.clear()
        cache[h] = res
        return res
    }

    fun blockedUrl(ctx: android.content.Context, url: String): Boolean {
        val u = url.lowercase()
        if (u.startsWith("data:") || u.startsWith("blob:") || u.startsWith("about:")) return false
        val host = try {
            android.net.Uri.parse(url).host
        } catch (t: Throwable) {
            null
        } ?: return false
        return blocked(ctx, host)
    }

    /** تحديث القايمة من الملف البعيد، لو الرابط متظبط والنتيجة أحدث. */
    fun refresh(ctx: android.content.Context, onNew: () -> Unit) {
        if (REMOTE_URL.isEmpty()) return
        Thread {
            try {
                val c = java.net.URL(REMOTE_URL).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/json")
                val text = c.inputStream.bufferedReader().use { it.readText() }
                val o = org.json.JSONObject(text)
                if (o.optInt("version", 0) > BUNDLED_VERSION && parse(text) != null) {
                    java.io.File(ctx.filesDir, CACHE_FILE).writeText(text)
                    synchronized(this) { data = null }
                    onNew()
                }
            } catch (t: Throwable) {
                // مفيش نت أو الملف مش صالح: بنكمل بالمدمج
            }
        }.start()
    }
}
