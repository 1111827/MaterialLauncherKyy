package com.kyy.launcher

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import kotlin.reflect.KMutableProperty0

/** Настройки одного модуля LSPosed: только они попадают в его резервную копию. */
enum class ModuleSettings(val id: String, val title: String, val props: () -> List<KMutableProperty0<*>>) {
    CHERRY("cherry", "CherryPick", {
        listOf(
            prefs::iconGlassOn, prefs::liLook, prefs::liMaterial, prefs::liBlur, prefs::liFrost, prefs::liRefraction,
            prefs::liEdge, prefs::liHighlight, prefs::liDispersion, prefs::liVibrancy, prefs::liOpacity, prefs::liSaturation,
            prefs::liLightening, prefs::liBloom, prefs::liSpread, prefs::liStrength, prefs::liHueAuto, prefs::liHue,
            prefs::liTintSat, prefs::liBright, prefs::folderTint, prefs::glassWidgets, prefs::animIos, prefs::genieStrength, prefs::genieCorner
        )
    }),
    SPRING("spring", "HyperSpring", {
        listOf(
            prefs::springAnim, prefs::springStyle, prefs::springBounce, prefs::springZoom, prefs::animSpeed,
            prefs::hsGenieWidth, prefs::hsPush, prefs::hsPushStrength
        )
    }),
    XMORPH("xmorph", "XMorph Clock", {
        listOf(
            // экран блокировки: часы, дата, виджеты, кнопки и отпечаток
            prefs::lockEnabled, prefs::lockClockX, prefs::lockClockY, prefs::lockClockScale, prefs::lockClockStyle,
            prefs::lockClockStretch, prefs::lockClockGap, prefs::lockClockFont, prefs::lockDate, prefs::lockWBattery,
            prefs::lockWAlarm, prefs::lockTorch, prefs::lockCamera, prefs::lockBtnGlass, prefs::lockHint,
            prefs::lockFpX, prefs::lockFpY, prefs::lockFpStyle, prefs::lockFpFit, prefs::lockScanMs, prefs::lockColor,
            // XMorph: цвет, анимация, свой текст и часы HyperOS
            prefs::xmColor, prefs::xmAnim, prefs::xmAlpha, prefs::xmShadow, prefs::xmGlass, prefs::xmText,
            prefs::xmHyper, prefs::hyW, prefs::hyH, prefs::hyRound, prefs::hyThick, prefs::hyFrost,
            prefs::hyGlass, prefs::hyColored, prefs::hyColor
        )
    });

    val fileName get() = "$title-settings.json"

    fun toJson(): String {
        val values = JSONObject()
        props().forEach { values.put(it.name, it.get()) }
        val json = JSONObject().put("app", "MaterialLauncher").put("module", id).put("values", values)
        if (this == XMORPH) putLockFiles(json)
        return json.toString(2)
    }

    /** false — это не копия настроек этого модуля; тогда ничего не меняется. */
    @Suppress("UNCHECKED_CAST")
    fun apply(text: String): Boolean {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return false
        if (json.optString("app") != "MaterialLauncher" || json.optString("module") != id) return false
        val values = json.optJSONObject("values") ?: return false
        for (p in props()) {
            val v = values.opt(p.name) ?: continue
            val old = p.get()
            when {
                old is Boolean && v is Boolean -> (p as KMutableProperty0<Boolean>).set(v)
                old is Int && v is Int -> (p as KMutableProperty0<Int>).set(v)
                old is String && v is String -> (p as KMutableProperty0<String>).set(v)
            }
        }
        if (this == XMORPH) applyLockFiles(json)
        // CherryPick Genie и HyperSpring вместе не работают: включённое в копии выключает другое
        if (this == CHERRY && prefs.animIos) setGenieAnim(true)
        if (this == SPRING && prefs.springAnim) setSpringAnim(true)
        return true
    }
}

/** Своя картинка отпечатка и свой шрифт часов — файлы, поэтому кладём их в копию целиком (Base64). */
private fun putLockFiles(json: JSONObject) {
    fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    val fp = File(App.ctx.filesDir, "lock_fp.png")
    if (prefs.lockFpImage.isNotEmpty() && fp.exists()) json.put("fingerprint", encode(fp.readBytes()))
    val font = prefs.lockClockFont
    if (font.startsWith(CustomFonts.PREFIX)) {
        val name = font.removePrefix(CustomFonts.PREFIX)
        CustomFonts.bytes(name)?.let { json.put("fontName", name).put("font", encode(it)) }
    }
}

private fun applyLockFiles(json: JSONObject) {
    fun decode(key: String) = runCatching { Base64.decode(json.getString(key), Base64.DEFAULT) }.getOrNull()
    val fp = decode("fingerprint")
    if (fp != null && runCatching { File(App.ctx.filesDir, "lock_fp.png").writeBytes(fp) }.isSuccess) {
        prefs.lockFpImage = System.currentTimeMillis().toString()
    } else removeFingerprintImage(App.ctx)   // в копии своей картинки нет — значит, стоял стандартный значок
    val font = decode("font")
    if (font != null) CustomFonts.restore(json.optString("fontName"), font)
    // шрифта из копии на телефоне так и нет — ставим шрифт темы
    val id = prefs.lockClockFont
    if (id.startsWith(CustomFonts.PREFIX) && id.removePrefix(CustomFonts.PREFIX) !in CustomFonts.list()) prefs.lockClockFont = "theme"
}

private fun toast(ctx: Context, text: String) = Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show()

private fun write(ctx: Context, uri: Uri, text: String): Boolean = runCatching {
    ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
}.getOrDefault(false)

private fun share(ctx: Context, m: ModuleSettings) {
    try {
        val f = File(File(ctx.cacheDir, "share").apply { mkdirs() }, m.fileName)
        f.writeText(m.toJson())
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.share", f)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(m.fileName, uri)
        ctx.startActivity(Intent.createChooser(send, "Настройки ${m.title}"))
    } catch (e: Exception) {
        toast(ctx, "Не удалось поделиться файлом")
    }
}

@Composable
fun ModuleBackupSection(m: ModuleSettings) {
    val ctx = LocalContext.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) toast(ctx, if (write(ctx, uri, m.toJson())) "Копия сохранена в файл" else "Не удалось сохранить файл")
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            toast(ctx, if (text != null && m.apply(text)) "Настройки ${m.title} загружены" else "Это не копия настроек ${m.title}")
        }
    }
    Section("Резервная копия")
    SettingsGroup {
        action("Сохранить в файл", "Настройки модуля ${m.title} в файле .json") { save.launch(m.fileName) }
        action("Поделиться", "Отправить файл с настройками") { share(ctx, m) }
        action("Загрузить из файла", "Заменит настройки этого модуля") { open.launch(arrayOf("application/json", "text/*", "*/*")) }
    }
}
