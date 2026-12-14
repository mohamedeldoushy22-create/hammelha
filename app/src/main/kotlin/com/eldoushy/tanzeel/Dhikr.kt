package com.eldoushy.tanzeel

/**
 * سطر الذكر في الرئيسية: نصوص متحققة بس، وكل واحد معاه مصدره.
 * مفيش نص من غير مصدر مكتوب، ومفيش صياغة من عندنا.
 */
object Dhikr {
    data class Item(val text: String, val source: String)

    val all = listOf(
        Item("أَلَا بِذِكْرِ اللَّهِ تَطْمَئِنُّ الْقُلُوبُ", "سورة الرعد، الآية ٢٨"),
        Item("والله إني لأستغفر الله وأتوب إليه في اليوم أكثر من سبعين مرة", "رواه البخاري (٦٣٠٧)"),
        Item("سبحان الله وبحمده، سبحان الله العظيم", "رواه مسلم (٢٦٩٤)"),
        Item("لا إله إلا الله وحده لا شريك له، له الملك وله الحمد، وهو على كل شيء قدير", "رواه البخاري (٣٢٩٣) ومسلم (٢٦٩١)"),
        Item("لا حول ولا قوة إلا بالله", "رواه البخاري (٦٣٨٤) ومسلم (٢٧٠٤)"),
        Item("فَاذْكُرُونِي أَذْكُرْكُمْ وَاشْكُرُوا لِي وَلَا تَكْفُرُونِ", "سورة البقرة، الآية ١٥٢"),
        Item("وَاذْكُر رَّبَّكَ إِذَا نَسِيتَ", "سورة الكهف، الآية ٢٤")
    )

    /**
     * رابط ملف الأذكار البعيد. فاضي معناها: بنشتغل على الملف المدمج والكاش بس.
     * الملف بيتقري مرة واحدة عند فتح التطبيق، ولو نسخته أحدث من الكاش بيحل محله.
     */
    const val REMOTE_URL = ""

    private const val CACHE = "adhikar.json"

    private var items: List<Item>? = null
    private var version: Int = 0
    private var order: MutableList<Int>? = null

    /** بيلاقي الملف: الكاش الأول، وبعده اللي جوه التطبيق. مفيش حالة فاضية أبداً. */
    fun items(ctx: android.content.Context): List<Item> {
        items?.let { return it }
        val cached = readCache(ctx)
        val list = if (cached != null && cached.isNotEmpty()) cached else all
        items = list
        return list
    }

    private fun readCache(ctx: android.content.Context): List<Item>? = try {
        val f = java.io.File(ctx.filesDir, CACHE)
        if (!f.exists()) null else parse(f.readText())
    } catch (t: Throwable) { null }

    private fun parse(raw: String): List<Item>? {
        return try {
            val o = org.json.JSONObject(raw)
            version = o.optInt("version", 0)
            val arr = o.optJSONArray("items")
            if (arr == null) {
                null
            } else {
                val out = ArrayList<Item>()
                for (i in 0 until arr.length()) {
                    val e = arr.getJSONObject(i)
                    val text = e.optString("text").trim()
                    val src = e.optString("source").trim()
                    if (text.isNotEmpty() && src.isNotEmpty()) out.add(Item(text, src))
                }
                if (out.isEmpty()) null else out
            }
        } catch (t: Throwable) {
            null
        }
    }

    /** بينده من الرئيسية: لو فيه رابط، بيجيب النسخة الأحدث في الخلفية ويسيب الكاش لو فشل. */
    fun refresh(ctx: android.content.Context, onNew: () -> Unit) {
        if (REMOTE_URL.isEmpty()) return
        Thread {
            try {
                val conn = java.net.URL(REMOTE_URL).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val remote = parse(raw) ?: return@Thread
                val remoteVersion = version
                val localVersion = currentVersion(ctx)
                if (remoteVersion <= localVersion) return@Thread
                java.io.File(ctx.filesDir, CACHE).writeText(raw)
                items = remote
                order = null
                onNew()
            } catch (t: Throwable) {
                // مفيش نت أو الملف مش موجود: بنفضل على اللي معانا
            }
        }.start()
    }

    private fun currentVersion(ctx: android.content.Context): Int = try {
        val f = java.io.File(ctx.filesDir, CACHE)
        if (!f.exists()) 0 else org.json.JSONObject(f.readText()).optInt("version", 0)
    } catch (t: Throwable) { 0 }

    /** واحد مختلف كل مرة: الترتيب بيتخلط مرة كل فتحة، ومفيش نص بيتكرر ورا نفسه. */
    fun pick(ctx: android.content.Context, prefs: Prefs): Item {
        val list = items(ctx)
        var o = order
        if (o == null || o.isEmpty()) {
            o = ArrayList((0 until list.size).shuffled())
            order = o
        }
        var idx = o.removeAt(0) % list.size
        if (idx == prefs.lastDhikr && o.isNotEmpty()) {
            val alt = o.removeAt(0)
            o.add(idx)
            idx = alt
        }
        prefs.lastDhikr = idx
        return list[idx]
    }
}
