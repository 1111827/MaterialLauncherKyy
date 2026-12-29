package com.kyy.launcher

// Идея и набор настроек — по XMorph Clock (github.com/Mahmud0808/XMorphClock); код здесь свой.
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

fun xmOn() = prefs.lspOn && prefs.modXm

private var xmDemo by mutableIntStateOf(0)

internal val XmColors = linkedMapOf(
    "white" to ("Белый" to listOf(Color.White, Color.White)),
    "sunset" to ("Закат" to listOf(Color(0xFFFFD36E), Color(0xFFFF5E8A))),
    "ocean" to ("Океан" to listOf(Color(0xFF8DF3FF), Color(0xFF5B7CFF))),
    "mint" to ("Мята" to listOf(Color(0xFFD8FFB0), Color(0xFF2FD6A5))),
    "lilac" to ("Сирень" to listOf(Color(0xFFF3D1FF), Color(0xFF9A7BFF)))
)

/** Цифры часов: смена минуты анимируется, цвет — градиент поверх букв. */
@Composable
fun XmText(cf: ClockFont, text: String, size: Dp, weight: FontWeight, color: Color, shadow: Boolean, modifier: Modifier = Modifier, stretch: Float = 1f, gap: Float = 0.7f) {
    val icons = clockGlass()
    val own = if (prefs.lockColor != 0) Color(prefs.lockColor) else null
    if (!xmOn()) {
        if (own != null) ClockText(cf, text, size, weight, own, shadow, modifier, stretch, gap)
        else if (icons && Build.VERSION.SDK_INT >= 33) ClockText(cf, text, size, weight, Color.White, false, modifier.iconGlassDigits(), stretch, gap)
        else ClockText(cf, text, size, weight, color, shadow, modifier, stretch, gap)
        return
    }
    val colors = own?.let { listOf(it, it) } ?: XmColors[prefs.xmColor]?.second ?: XmColors.getValue("white").second
    val glass = own == null && (prefs.xmGlass || icons) && liquidSupported()
    val plain = own == null && (prefs.xmColor == "white" || glass)
    val layer = if (own == null && icons && Build.VERSION.SDK_INT >= 33) modifier.iconGlassDigits()
    else if (glass && Build.VERSION.SDK_INT >= 33) modifier.glassDigits(size, prefs.xmAlpha / 100f)
    else modifier.graphicsLayer { alpha = prefs.xmAlpha / 100f; compositingStrategy = CompositingStrategy.Offscreen }
    AnimatedContent(
        targetState = text to xmDemo,
        modifier = layer
            .drawWithContent {
                drawContent()
                if (!plain) drawRect(Brush.verticalGradient(colors), blendMode = BlendMode.SrcIn)
            },
        transitionSpec = {
            when (prefs.xmAnim) {
                "roll" -> (slideInVertically(tween(600)) { it } + fadeIn(tween(600))) togetherWith (slideOutVertically(tween(600)) { -it } + fadeOut(tween(400)))
                "slide" -> (slideInHorizontally(tween(500)) { it } + fadeIn(tween(500))) togetherWith (slideOutHorizontally(tween(500)) { -it } + fadeOut(tween(300)))
                "flip" -> (expandVertically(tween(300, 300)) + fadeIn(tween(1, 300))) togetherWith (shrinkVertically(tween(300)) + fadeOut(tween(300)))
                "fade" -> fadeIn(tween(700)) togetherWith fadeOut(tween(700))
                else -> EnterTransition.None togetherWith ExitTransition.None
            }
        },
        label = "xm"
    ) { ClockText(cf, it.first, size, weight, Color.White, shadow && plain && !glass && prefs.xmShadow, Modifier, stretch, gap) }
}

/** Ползунки положения часов: пальцем по предпросмотру ровно не поставить. */
internal fun GroupBuilder.clockPositionRows() {
    fun percent(v: Int) = "${v / 10},${v % 10}%"
    slider("Положение по горизонтали", percent(prefs.lockClockX), prefs.lockClockX.toFloat(), 0f..1000f) { prefs.lockClockX = it.roundToInt() }
    slider("Положение по вертикали", percent(prefs.lockClockY), prefs.lockClockY.toFloat(), 0f..1000f) { prefs.lockClockY = it.roundToInt() }
    action("Выровнять по центру", "Ставит часы ровно посередине по горизонтали") { prefs.lockClockX = 500 }
}

private class XmFace(val name: String, val font: String, val style: String, val color: String, val anim: String)
private val XmFaces = listOf(
    XmFace("Pixel", "theme", "stack", "white", "roll"),
    XmFace("Неон", "theme", "stack", "ocean", "fade"),
    XmFace("Элегант", "cursive", "line", "lilac", "fade"),
    XmFace("Цифровой", "ios", "stack", "mint", "flip"),
    XmFace("Закат", "ios", "line", "sunset", "slide")
)

@Composable
fun XmPage() {
    // пропорции как у телефона: то, что видно здесь, так же встанет на экране блокировки
    Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
        LockPreview(Modifier.fillMaxWidth(.8f).aspectRatio(9f / 19.5f), "clock")
    }
    Section("Положение часов")
    SettingsGroup { clockPositionRows() }
    LockColorSection()
    LockDepthSection()
    Section("Часы HyperOS")
    SettingsGroup {
        toggle("Часы HyperOS", prefs.xmHyper, "Тяните дугу в правом нижнем углу часов") {
            prefs.xmHyper = it
            if (it) prefs.lockEnabled = true
        }
        if (prefs.xmHyper) {
            slider("Толщина", "${prefs.hyThick}%", prefs.hyThick.toFloat(), 14f..44f) { prefs.hyThick = it.toInt() }
            slider("Закругление", "${prefs.hyRound}%", prefs.hyRound.toFloat(), 0f..100f) { prefs.hyRound = it.toInt() }
            slider("Растяжение в ширину", "${prefs.hyW}", prefs.hyW.toFloat(), 100f..360f) { prefs.hyW = it.toInt() }
            slider("Растяжение в высоту", "${prefs.hyH}", prefs.hyH.toFloat(), 60f..600f) { prefs.hyH = it.toInt() }
            slider("Прозрачность", "${100 - prefs.xmAlpha}%", (100 - prefs.xmAlpha).toFloat(), 0f..80f) { prefs.xmAlpha = 100 - it.toInt() }
            if (liquidSupported()) toggle("Стеклянные", prefs.hyGlass, "Преломляют картинку под цифрами") { prefs.hyGlass = it }
            if (prefs.hyGlass && liquidSupported()) slider("Матовость", "${prefs.hyFrost}%", prefs.hyFrost.toFloat(), 0f..100f) { prefs.hyFrost = it.toInt() }
            toggle("Цветные", prefs.hyColored) { prefs.hyColored = it }
            if (prefs.hyColored) block("Цвет") {
                WrapChips(listOf("palette" to "Палитра") + XmColors.filterKeys { it != "white" }.map { it.key to it.value.first }, prefs.hyColor) { prefs.hyColor = it }
            }
        }
    }
    Section("Готовые циферблаты")
    SettingsGroup {
        if (!prefs.lockEnabled) toggle("Экран блокировки лаунчера", false, "Нужен для этих часов") { prefs.lockEnabled = it }
        block("Стиль") {
            WrapChips(XmFaces.map { it.name to it.name }, "") { n ->
                val f = XmFaces.first { it.name == n }
                prefs.lockClockFont = f.font; prefs.lockClockStyle = f.style; prefs.xmColor = f.color; prefs.lockColor = 0; prefs.xmGlass = false; prefs.xmAnim = f.anim
            }
        }
        block("Шрифт") { WrapChips(LockClockFonts.presets.map { it.id to it.label }, prefs.lockClockFont) { prefs.lockClockFont = it } }
        block("Расположение цифр") { ConnectedChoice(listOf("stack" to "Столбиком", "line" to "В строку"), prefs.lockClockStyle) { prefs.lockClockStyle = it } }
    }
    Section("Цвет и анимация")
    SettingsGroup {
        if (!prefs.xmHyper) {
        if (liquidSupported()) toggle("Стеклянные часы", prefs.xmGlass, "Цифры преломляют картинку из настроек стекла") { prefs.xmGlass = it }
        else toggle("Стеклянные часы", false, "Нужен Android 13 или новее") {}
        if (!prefs.xmGlass || !liquidSupported()) block("Цвет") { WrapChips(XmColors.map { it.key to it.value.first }, prefs.xmColor) { prefs.xmColor = it } }
        }
        block("Смена цифр") {
            WrapChips(listOf("roll" to "Прокрутка", "flip" to "Переворот", "fade" to "Растворение", "slide" to "Сдвиг", "none" to "Нет"), prefs.xmAnim) { prefs.xmAnim = it; xmDemo++ }
        }
        action("Показать анимацию") { xmDemo++ }
        if (!prefs.xmHyper) slider("Непрозрачность", "${prefs.xmAlpha}%", prefs.xmAlpha.toFloat(), 20f..100f) { prefs.xmAlpha = it.toInt() }
        if (!prefs.xmGlass || !liquidSupported()) toggle("Тень у белых цифр", prefs.xmShadow) { prefs.xmShadow = it }
    }
    Section("Размер и элементы")
    SettingsGroup {
        slider("Размер", "${prefs.lockClockScale}%", prefs.lockClockScale.toFloat(), 30f..300f) { prefs.lockClockScale = it.toInt() }
        slider("Расстояние между строками", "${prefs.lockClockGap}%", prefs.lockClockGap.toFloat(), 30f..110f) { prefs.lockClockGap = it.toInt() }
        toggle("Дата", prefs.lockDate) { prefs.lockDate = it }
        toggle("Заряд батареи", prefs.lockWBattery) { prefs.lockWBattery = it }
        toggle("Ближайший будильник", prefs.lockWAlarm) { prefs.lockWAlarm = it }
        block("Свой текст") { OutlinedTextField(prefs.xmText, { prefs.xmText = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
    }
    HintText("Часы можно двигать пальцем и менять размер щипком прямо в предпросмотре.")
    ModuleBackupSection(ModuleSettings.XMORPH)
}
