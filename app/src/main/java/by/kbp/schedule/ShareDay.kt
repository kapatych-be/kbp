package by.kbp.schedule

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun label(text: String, size: Float, color: Int, width: Int, bold: Boolean = false): StaticLayout {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
    return StaticLayout.Builder.obtain(text,0,text.length,paint,width).setIncludePad(false).build()
}

internal fun renderDay(group: String, date: String, status: String, rows: List<PairRow>): Bitmap {
    val ink = 0xff162322.toInt()
    val accent = 0xff113f40.toInt()
    val muted = 0xff40504e.toInt()
    val white = 0xffffffff.toInt()
    val changed = 0xff805000.toInt()
    val blocks = rows.map { row ->
        val entry = row.entry
        val title = label(entry.subject,42f,ink,770,true)
        val details = label(entry.details,32f,muted,770)
        Triple(row,title,details)
    }
    val heading = label("$group  ·  $date",50f,white,944,true)
    val caption = label(status,29f,muted,944)
    val top = 108 + heading.height
    val height = top + blocks.sumOf { (row,title,details) ->
        title.height + details.height + if (row.entry.added) 104 else 64
    } + (if (blocks.isEmpty()) 144 else 0) + caption.height + 94
    require(height in 1..8192)
    val bitmap = Bitmap.createBitmap(1080,height,Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    fun draw(layout: StaticLayout, x: Int, y: Int) {
        canvas.save()
        canvas.translate(x.toFloat(),y.toFloat())
        layout.draw(canvas)
        canvas.restore()
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawColor(white)
    paint.color = accent
    canvas.drawRect(0f,0f,1080f,top.toFloat(),paint)
    draw(label("ПАРЫ КБП",26f,0xffffdb80.toInt(),944,true),68,28)
    draw(heading,68,72)
    var y = top
    if (blocks.isEmpty()) { draw(label("В этот день пар нет",38f,ink,944),68,y+44); y += 144 }
    for ((row,title,details) in blocks) {
        val added = row.entry.added
        paint.color = if (added) 0xffffe4a5.toInt() else 0xffd8e8e4.toInt()
        canvas.drawCircle(104f,y+74f,42f,paint)
        val number = label(row.number.toString(),36f,if (added) changed else accent,100,true)
        draw(number,104-(number.getLineWidth(0)/2).toInt(),y+74-number.height/2)
        y += 28
        if (added) { draw(label("Замена",29f,changed,770,true),184,y); y += 40 }
        draw(title,184,y)
        y += title.height + 8
        draw(details,184,y)
        y += details.height + 28
        paint.color = 0xffc4cec9.toInt()
        canvas.drawRect(68f,y.toFloat(),1012f,y+2f,paint)
    }
    draw(caption,68,y+38)
    return bitmap
}

internal suspend fun Context.shareDay(group: String, date: String, status: String, rows: List<PairRow>) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(cacheDir,"shared-schedules").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
        val file = File.createTempFile("kbp-", ".png", dir)
        val bitmap = renderDay(group,date,status,rows)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        } finally { bitmap.recycle() }
        FileProvider.getUriForFile(this@shareDay,"$packageName.files",file)
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM,uri)
        clipData = ClipData.newUri(contentResolver,"Расписание",uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(send,"Поделиться расписанием"))
}
