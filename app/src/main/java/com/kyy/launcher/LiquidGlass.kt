package com.kyy.launcher

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.max
import kotlin.math.min

/**
 * Liquid Glass: одна настройка. refract (0..100) задаёт силу всего эффекта сразу: изгиб обоев на кромке,
 * лёгкую радужную окантовку и «жидкое» искажение внутри. Блики, ширина линзы, насыщенность и свет подобраны
 * один раз и не настраиваются. Вторая настройка, прозрачность, живёт отдельно (через альфу подкраски).
 */
class LiquidParams(val edge: Int, val bend: Int, val refract: Int)

/** Тема «Liquid Glass»: всё в стекле, без плашек Material. */
fun glassUi() = prefs.uiStyle == "glass"

/** Подложка внутренних плиток на стеклянных панелях; в Material остаётся цвет темы. */
fun glassFill(c: Color): Color = if (glassUi()) Color.White.copy(alpha = .12f) else c

fun folderLiquid() = LiquidParams(prefs.glassEdge, prefs.glassBend, if (prefs.glassRefractOn) prefs.glassRefract else 0)

fun dockLiquid() = folderLiquid()

/** Шейдер использует RuntimeShader, он есть с Android 13. */
fun liquidSupported() = Build.VERSION.SDK_INT >= 33

/**
 * Слой «жидкого стекла» по размеру плашки. boundsLeft/Top — положение плашки в окне (px), bmp — копия обоев (WallSnap).
 * tint/tintAlpha — цвет и плотность подкраски (из «Прозрачности»).
 */
@RequiresApi(33)
@Composable
fun LiquidGlassLayer(
    modifier: Modifier, shape: Shape, bmp: Bitmap,
    boundsLeft: Float, boundsTop: Float,
    p: LiquidParams, tint: Color, tintAlpha: Float,
    /** Если задан, положение плашки на экране берётся из него при каждой отрисовке (листание страниц без перекомпозиции). */
    boundsProvider: (() -> androidx.compose.ui.geometry.Offset)? = null
) {
    // форма та же, что у значков, настройки — из раздела Liquid Glass
    IconGlassLayer(modifier, shape, bmp) {
        boundsProvider?.invoke() ?: androidx.compose.ui.geometry.Offset(boundsLeft, boundsTop)
    }
}

/** Текст и значки на стеклянной плашке берут читаемый цвет. */
@Composable
fun GlassContent(content: @Composable () -> Unit) {
    if (!liquidSupported()) { content(); return }
    val on = if (panelsTinted()) tintedOnColor() else iconGlassTextColor()
    val s = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.material3.MaterialTheme(
        colorScheme = s.copy(onSurface = on, onSurfaceVariant = on.copy(alpha = .75f), outlineVariant = on.copy(alpha = .25f))
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides on) { content() }
    }
}

/**
 * Размытый фон для окон в теме Liquid Glass (меню приложений, настройки). Рисует ту же картинку, что преломляет стекло,
 * сильно размытую и затемнённую; сквозь него не просвечивает рабочий стол.
 */
@Composable
fun GlassBackdrop(modifier: Modifier = Modifier, dim: Float = .45f) {
    val ctx = LocalContext.current
    val v = (ctx as? MainActivity)?.resume?.intValue ?: 0
    val bmp = remember(v, WallSnap.revision) { WallSnap.get(ctx, v) }
    val dm = ctx.resources.displayMetrics
    // размываем один раз заранее: живое размытие во весь экран пересчитывалось на каждом кадре прокрутки
    val soft = bmp?.let { BlurredCopy.get(it, 16f * dm.density, dm.widthPixels, dm.heightPixels) }
    Box(modifier.background(Color.Black)) {
        if (soft != null) Image(
            soft.asImageBitmap(), null,
            Modifier.fillMaxSize().graphicsLayer { scaleX = 1.12f; scaleY = 1.12f },
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    }
}

/** В теме Liquid Glass плашка из настоящего стекла, иначе обычная плашка цвета. */
@Composable
fun GlassOr(
    shape: Shape, color: Color, modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit
) {
    if (menuGlass()) GlassPlate(
        shape, color, true, prefs.glassTransp, 0, if (panelsTinted()) "tinted" else "mono_black", modifier, contentAlignment, folderLiquid()
    ) { GlassContent { content() } } else Box(modifier.clip(shape).background(color), contentAlignment = contentAlignment, content = content)
}
