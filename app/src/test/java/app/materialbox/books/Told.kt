package app.materialbox.books

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.ByteArrayOutputStream
import java.io.File

/** Made-up answers of AniList and RanobeDB, in their own form, and made-up manga. */
object Told {
    private val manga = listOf("Lantern Street", "Salt and Thunder", "The Quiet Swordsman", "Moonlit Bakery", "Paper Dragons")
    private val novels = listOf("The Tide Mage", "A Clerk in Another World", "Winter Academy")
    private fun media(id: Int, t: String, home: String, extra: String) = """{"id":$id,"title":{"english":"$t","romaji":"$t no Uta"},"averageScore":${88 - id % 10},"countryOfOrigin":"JP","description":"A boy lights the lamps of a town that sleeps through the day.<br><br>One night, somebody has lit them already.","startDate":{"year":2016},"coverImage":{"extraLarge":"$home/b/id/${id % 100}-L.jpg"},"genres":["Fantasy","Mystery"],"staff":{"edges":[{"role":"Translator (English)","node":{"name":{"full":"Somebody"}}},{"role":"Story & Art","node":{"name":{"full":"Ren Hoshino"}}}]},$extra}"""
    fun anilist(sent: String, home: String): String {
        if ("Viewer" in sent) return """{"data":{"Viewer":{"name":"Alex"}}}"""
        if ("SaveMediaListEntry" in sent) return """{"data":{"SaveMediaListEntry":{"id":1}}}"""
        val novel = "format:NOVEL" in sent; val all = (if (novel) novels else manga).mapIndexed { i, t -> media((if (novel) 200 else 100) + i, t, home, if (i == 0) """"volumes":4,"status":"FINISHED"""" else """"volumes":null,"status":"RELEASING"""") }
        fun page(l: List<String>) = l.joinToString(",", """{"media":[""", "]}")
        return """{"data":""" + (if ("TRENDING" in sent) """{"now":${page(all)},"all":${page(all.reversed())}}""" else { val id = Regex(""""id":(\d+)""").find(sent)?.groupValues?.get(1)?.toInt(); """{"Page":${page(if (id != null) listOf(all[id % 100]) else all.filter { a -> Regex(""""q":"([^"]+)""").find(sent)!!.groupValues[1].let { a.contains(it, true) } })}}""" }) + "}"
    }
    fun ranobe(at: String) = if (at == "series") """{"series":[{"id":9,"title":"The Tide Mage","romaji":null,"romaji_orig":"Ushio no Majutsushi","c_num_books":4,"c_start_date":20150201,"c_end_date":99999999,"book":{"image":{"filename":"5.jpg","nsfw":false}}},{"id":8,"title":"The Tide Mage Short Stories","c_num_books":1,"c_start_date":20190101,"c_end_date":20190101,"book":{"image":{"filename":"6.jpg","nsfw":true}}}]}"""
    else """{"series":{"id":9,"title":"The Tide Mage","romaji_orig":"Ushio no Majutsushi","publication_status":"ongoing","c_start_date":20150201,"anilist_id":200,"rating":{"score":8.46,"count":5},"book_description":{"description":"A mage who can only move water moves to the desert.\n\n[From [A Press](https://a.example/x)]"},"staff":[{"role_type":"artist","romaji":"No One","name":"x"},{"role_type":"author","romaji":"Aki Mori","name":"森"}],"tags":[{"name":"fantasy","ttype":"genre"},{"name":"desert","ttype":"tag"}],"books":[""" +
        listOf("Part 1 Volume 1" to """"en":20160301,"ja":20150201""", "Part 1 Volume 2" to """"en":20160801,"ja":20150601""", "Part 2 Volume 1" to """"en":29990101,"ja":20160101""", "Part 2 Volume 2" to """"ja":20160601""").withIndex().reversed().joinToString(",") { (i, b) -> """{"id":$i,"title":"The Tide Mage ${b.first}","sort_order":${i + 1},"book_type":"main","c_release_date":20150201,"c_release_dates":{${b.second}},"image":{"filename":"$i.jpg","nsfw":false}}""" } + ""","""+"""{"id":77,"title":"The Tide Mage Fan Book","sort_order":9,"book_type":"sub","c_release_date":20170101}]}}"""

    /** A page with a few panels, or a plain one of [w] by [h]. */
    fun page(n: Int, w: Int = 420, h: Int = 620, plain: Boolean = false): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (plain) c.drawColor(Color.HSVToColor(floatArrayOf(n * 40f % 360, 0.5f, 0.8f))) else {
            c.drawColor(Color.WHITE); val rows = 2 + n % 2; var y = 14f
            for (i in 0 until rows) { val z = y + (h - 14f) / rows - 14f; val cut = w * (0.35f + (n * 7 + i * 3) % 4 * 0.1f); for ((l, q) in listOf(14f to cut - 5, cut + 5 to w - 14f)) { p.style = Paint.Style.FILL; p.color = if ((n + i + l.toInt()) % 3 == 0) 0xFF333338.toInt() else 0xFFDCDCE2.toInt(); c.drawRect(l, y, q, z, p); p.color = Color.WHITE; c.drawOval(l + 12, y + 12, l + 110, y + 62, p); p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.BLACK; c.drawRect(l, y, q, z, p) }; y = z + 14f }
            p.style = Paint.Style.FILL; p.textSize = 30f; c.drawText("${n + 1}", w / 2f, h - 20f, p)
        }
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
    }
    fun cbz(pages: Int = 9, wide: Int? = 5): File = Books.zip(*((0 until pages).map { "ch1/page ${it + 1}.png" to page(it, if (it == wide) 840 else 420) } + ("ch1/notes.txt" to "x") + ("__MACOSX/ch1/._page 1.png" to "x")).toTypedArray())
}
