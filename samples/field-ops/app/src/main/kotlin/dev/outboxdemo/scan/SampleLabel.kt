package dev.outboxdemo.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

/**
 * Draws a printed shelf-edge label: product name, price, and a real EAN-13 barcode.
 * The emulator camera only shows a virtual room, so this is what proves ML Kit end to end there.
 * The price on the sample is deliberately a little different from the system price.
 */
object SampleLabel {
    val sku: Sku get() = Catalogue.all.first()
    const val PRINTED_PRICE = "Rs 189.00"

    fun render(): Bitmap {
        val w = 1000
        val h = 620
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

        ink.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        ink.textSize = 64f
        c.drawText(sku.name, 60f, 100f, ink)
        ink.textSize = 150f
        c.drawText(PRINTED_PRICE, 60f, 270f, ink)

        // 95 modules at 6 px = 570 px, with a 9 module quiet zone either side.
        val module = 6f
        val left = 60f + 9 * module
        val top = 320f
        val barH = 190f
        Ean13.modules(sku.code).forEachIndexed { i, dark ->
            if (dark) c.drawRect(left + i * module, top, left + (i + 1) * module, top + barH, ink)
        }
        ink.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        ink.textSize = 40f
        c.drawText(sku.code, left, top + barH + 50f, ink)
        return bmp
    }
}
