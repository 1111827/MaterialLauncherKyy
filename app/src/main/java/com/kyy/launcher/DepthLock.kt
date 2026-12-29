package com.kyy.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun bgFile(c: Context) = File(c.filesDir, "lock_bg.jpg")
private fun topFile(c: Context) = File(c.filesDir, "lock_top.png")
private fun toast(c: Context, t: String) = Toast.makeText(c, t, Toast.LENGTH_LONG).show()
private fun changed() { prefs.lockLayers = System.currentTimeMillis().toString() }

/** Слои экрана блокировки: фон и передний план. Оба null, если эффект выключен или фото не выбрано. */
@Composable
fun rememberLockLayers(): Pair<ImageBitmap?, ImageBitmap?> {
    val ctx = LocalContext.current.applicationContext
    val on = prefs.lockDepth
    val stamp = prefs.lockLayers
    return produceState<Pair<ImageBitmap?, ImageBitmap?>>(null to null, on, stamp) {
        value = if (!on) null to null else withContext(Dispatchers.IO) {
            val bg = runCatching { BitmapFactory.decodeFile(bgFile(ctx).path)?.asImageBitmap() }.getOrNull()
            val top = if (bg == null) null else runCatching { BitmapFactory.decodeFile(topFile(ctx).path)?.asImageBitmap() }.getOrNull()
            bg to top
        }
    }.value
}

/** Читает фото (с учётом поворота) и обрезает по центру под экран: так оба слоя совпадают точка в точку. */
private fun load(c: Context, uri: Uri): Bitmap? = runCatching {
    val dm = c.resources.displayMetrics
    val w = dm.widthPixels
    val h = maxOf(dm.heightPixels, w * 195 / 90)
    val src = if (Build.VERSION.SDK_INT >= 28) {
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            val k = maxOf(w.toFloat() / info.size.width, h.toFloat() / info.size.height)
            if (k < 1f) d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
        }
    } else c.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
    crop(src, w, h)
}.getOrNull()

private fun crop(src: Bitmap, w: Int, h: Int): Bitmap {
    val k = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val m = android.graphics.Matrix()
    m.setScale(k, k)
    m.postTranslate((w - src.width * k) / 2f, (h - src.height * k) / 2f)
    android.graphics.Canvas(out).drawBitmap(src, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    return out
}

private fun saveBg(c: Context, b: Bitmap) {
    topFile(c).delete()
    bgFile(c).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    changed()
}

private fun saveTop(c: Context, b: Bitmap) {
    topFile(c).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    changed()
}

/** Автоматически вырезает передний план из фона. */
private fun cutOut(c: Context) {
    val bg = BitmapFactory.decodeFile(bgFile(c).path) ?: return toast(c, "Сначала выберите фото фона")
    val seg = SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    val failed = "Не получилось. Если это первый раз, модель ещё скачивается (нужен интернет): повторите через минуту"
    fun run() {
        seg.process(InputImage.fromBitmap(bg, 0))
            .addOnSuccessListener { r ->
                val fg = r.foregroundBitmap
                if (fg == null) toast(c, "На фото не нашлось переднего плана. Добавьте свой верхний слой")
                else { saveTop(c, fg); toast(c, "Готово") }
                seg.close()
            }
            .addOnFailureListener { toast(c, failed); seg.close() }
    }
    toast(c, "Вырезаю передний план…")
    ModuleInstall.getClient(c).installModules(ModuleInstallRequest.newBuilder().addApi(seg).build())
        .addOnSuccessListener { run() }
        .addOnFailureListener { toast(c, failed); seg.close() }
}

/** Есть ли в картинке прозрачные места (проверяем по уменьшенной копии). */
private fun hasHoles(b: Bitmap): Boolean {
    val s = Bitmap.createScaledBitmap(b, 48, 96, true)
    var n = 0
    for (x in 0 until s.width) for (y in 0 until s.height) if ((s.getPixel(x, y) ushr 24) < 128) n++
    return n > 48 * 96 / 20
}

@Composable
fun LockDepthSection() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val b = withContext(Dispatchers.IO) { load(ctx, uri)?.also { saveBg(ctx, it) } }
            if (b == null) toast(ctx, "Не удалось открыть фото") else cutOut(ctx)
        }
    }
    val pickTop = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val b = withContext(Dispatchers.IO) { load(ctx, uri) }
            when {
                b == null -> toast(ctx, "Не удалось открыть фото")
                !bgFile(ctx).exists() -> toast(ctx, "Сначала выберите фото фона")
                !hasHoles(b) -> toast(ctx, "Нужна PNG с прозрачным фоном, иначе она закроет часы целиком")
                else -> saveTop(ctx, b)
            }
        }
    }
    Section("Эффект глубины")
    SettingsGroup {
        toggle("Часы за передним планом", prefs.lockDepth, "Фото становится фоном экрана блокировки, передний план ложится поверх часов") {
            prefs.lockDepth = it
        }
        if (prefs.lockDepth) {
            action("Выбрать фото (авто)", "Передний план вырежется сам") { pickBg.launch("image/*") }
            action("Вырезать ещё раз", "Если с первого раза не получилось") { cutOut(ctx) }
            action("Свой верхний слой", "PNG с прозрачным фоном того же размера, что и фото") { pickTop.launch("image/*") }
            action("Убрать верхний слой") { topFile(ctx).delete(); changed() }
        }
    }
}

private val ClockColors = listOf(
    "white" to "Белый", "black" to "Чёрный", "red" to "Красный", "orange" to "Оранжевый", "yellow" to "Жёлтый",
    "green" to "Зелёный", "blue" to "Синий", "pink" to "Розовый"
)

private fun colorOf(k: String): Int = when (k) {
    "white" -> 0xFFFFFFFF.toInt()
    "black" -> 0xFF111111.toInt()
    "red" -> 0xFFE53935.toInt()
    "orange" -> 0xFFFF8A33.toInt()
    "yellow" -> 0xFFFFD54A.toInt()
    "green" -> 0xFF43C76A.toInt()
    "blue" -> 0xFF4A8CFF.toInt()
    "pink" -> 0xFFFF7EB6.toInt()
    else -> 0
}

@Composable
fun LockColorSection() {
    var dialog by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    Section("Цвет часов")
    SettingsGroup {
        block("Цвет") {
            val sel = if (prefs.lockColor == 0) "auto" else ClockColors.firstOrNull { colorOf(it.first) == prefs.lockColor }?.first ?: ""
            WrapChips(listOf("auto" to "Как было") + ClockColors, sel) { prefs.lockColor = colorOf(it) }
        }
        action("Любой цвет…", "Открыть палитру") { dialog = true }
        item { HintText("Свой цвет заменяет цвета циферблата. «Как было» возвращает их.") }
    }
    if (dialog) ColorPickerDialog(if (prefs.lockColor != 0) prefs.lockColor else accent, { dialog = false }, "Цвет часов") {
        prefs.lockColor = it
        dialog = false
    }
}
