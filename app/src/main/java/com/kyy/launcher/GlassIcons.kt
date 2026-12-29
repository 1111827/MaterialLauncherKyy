package com.kyy.launcher

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.max
import android.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.unit.dp

/** Жидкие иконки работают только с шейдером (Android 13+). */
fun iconGlassActive() = cherryOn() && prefs.iconGlassOn && liquidSupported()

internal fun tintStrength() = prefs.liStrength.coerceIn(0, 100) / 100f

/** Цвет тонированных значков: оттенок из палитры (обои или выбранный акцент) либо с ползунка. */
@Composable
internal fun glassTintColor(): Color {
    var hue = prefs.liHue.toFloat().coerceIn(0f, 360f)
    val strength = tintStrength()
    var sat = strength
    if (prefs.liHueAuto) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(MaterialTheme.colorScheme.primary.toArgb(), hsv)
        hue = hsv[0]
        if (hsv[1] < .05f) sat = 0f   // монохромная палитра остаётся серой
    }
    val bright = (prefs.liBright / 100f).coerceIn(0f, 1f)
    return Color.hsv(hue, sat, 1f + (bright - 1f) * strength)   // на нуле чистый белый, как у прозрачных
}

private const val ICON_AGSL = """
uniform shader backdrop;
uniform float useImage;
uniform float2 size;
uniform float radius;
uniform float unit;   // размер значка: кромка на больших плашках такая же, как на значке
uniform float band;
uniform float amount;
uniform float light;
uniform float dispersion;
uniform float vibrancy;
uniform float blur;
uniform float saturation;
uniform float lightening;
uniform float bloom;
uniform float spread;
uniform float4 tint;

float3 tap(float2 q) { return float3(backdrop.eval(q).rgb); }

float3 soft(float2 q) {
    if (blur < 0.5) return tap(q);
    float3 sum = tap(q) * 2.0;
    for (int i = 0; i < 12; i++) {
        float a = float(i) * 2.39996;
        float r = blur * sqrt((float(i) + 0.5) / 12.0);
        sum += tap(q + float2(cos(a), sin(a)) * r);
    }
    return sum / 14.0;
}

half4 main(float2 xy) {
    float2 hb = size * 0.5;
    float2 c = xy - hb;
    float r = min(radius, min(hb.x, hb.y));
    float2 q = abs(c) - hb + r;
    float2 o = max(q, float2(0.0));
    float len = length(o);
    float d = len + min(max(q.x, q.y), 0.0) - r;
    float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float2 n = sign(c) * (len > 0.0001 ? o / max(len, 0.0001) : axis);
    float t = clamp(1.0 + d / max(band, 0.5), 0.0, 1.0);
    float2 bent = n;
    float ex = sign(c.x) * max(abs(c.x) - (hb.x - unit * 0.5), 0.0) / max(unit * 0.5, 1.0);
    bent.x += clamp(ex, -1.0, 1.0) * abs(n.y) * 0.8;
    float2 at = xy - bent * (1.0 - sqrt(max(0.0, 1.0 - t * t))) * amount;
    float3 col = tint.rgb;
    float a = tint.a;
    if (useImage > 0.5) {
        float3 img = soft(at);
        if (dispersion > 0.01) {
            float2 s = n * t * t * min(amount * 0.22, unit * 0.025) * dispersion;
            img.r = tap(at + s).r;
            img.b = tap(at - s).b;
        }
        float luma = dot(img, float3(0.2126, 0.7152, 0.0722));
        img = clamp(mix(float3(luma), img, vibrancy * saturation), 0.0, 1.0);
        img = lightening > 0.0 ? mix(img, float3(1.0), lightening) : img * (1.0 + lightening);
        if (bloom > 0.0) {
            float3 halo = max(tap(at + float2(spread, spread)), tap(at - float2(spread, spread)));
            float lift = smoothstep(0.44, 0.89, dot(halo, float3(0.2126, 0.7152, 0.0722)));
            img += (1.0 - img) * lift * bloom;
        }
        col = mix(img, tint.rgb, tint.a);
        a = 1.0;
    }
    float side = abs(dot(n, float2(0.7071, 0.7071)));
    float rim = 1.0 - smoothstep(0.0, max(1.0, unit * 0.035), abs(d));
    float shine = clamp(side * rim * light, 0.0, 1.0);
    col = mix(col, float3(1.0), shine);
    a = max(a, shine);
    return half4(half3(col * a), half(a));
}
"""

/** Один шейдер на все значки: компилировать его для каждой ячейки списка дорого. */
@RequiresApi(33)
private object IconGlass {
    val shader = RuntimeShader(ICON_AGSL)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
}

/** Стеклянный значок по модели CherryPick Icons: линза по обоям и выделенный из значка рисунок. */
@RequiresApi(33)
@Composable
fun GlassAppIcon(app: AppInfo, size: Dp) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val resumeV = (ctx as? MainActivity)?.resume?.intValue ?: 0
    val wall = remember(resumeV, WallSnap.revision) { WallSnap.get(ctx, resumeV) }
    if (wall == null) { PlainAppIcon(app, size); return }

    // Набор значков и своя картинка берутся как есть, остальные — родной значок в полных цветах
    val custom = AppOverrides.usePack(app.pkg).isNotEmpty() || AppOverrides.stamp(app.pkg) != 0L
    val own = glassTintColor()
    val look = prefs.liLook
    val glyphTint: Int? = when (look) {
        1 -> Color.White.toArgb()
        // на сильной покраске светлой плашки белый рисунок не читается, поэтому он темнеет
        2 -> (if (tintStrength() >= .6f && own.luminance() > .45f) lerp(own, Color.Black, .75f)
              else lerp(Color.White, lerp(own, Color.White, .75f), (prefs.liStrength / 10) / 10f)).toArgb()
        else -> null
    }
    val fromPack = if (custom) rememberAppIconRes(app)?.first else null
    // готовый рисунок берём из кэша: иначе при прокрутке списка он вырезается заново для каждой ячейки
    val glyphKey = "${app.pkg}|$glyphTint|${System.identityHashCode(fromPack)}"
    var glyph by remember(glyphKey) { mutableStateOf(IconCache.glyphs.get(glyphKey)) }
    LaunchedEffect(glyphKey) {
        if (glyph != null || (custom && fromPack == null)) return@LaunchedEffect
        glyph = withContext(Dispatchers.Default) {
            runCatching {
                val source = fromPack?.asAndroidBitmap() ?: renderIcon(ctx, app, false, 0, android.graphics.Color.WHITE)
                val (bitmap, plate) = extractGlyph(source, glyphTint)
                bitmap.asImageBitmap() to plate
            }.getOrNull()
        }?.also { IconCache.glyphs.put(glyphKey, it) }
    }

    val shapeName = AppOverrides.shapeName(app.pkg)
    val shape = shapeOf(shapeName)
    val rounding = when (shapeName) {
        "square" -> prefs.squareCorner.coerceIn(0, 50) / 100f
        "squircle" -> .34f
        "rounded" -> .22f
        else -> .5f
    }
    val base = when (look) {
        1 -> Color.White
        2 -> own
        else -> glyph?.let { Color(it.second) } ?: Color.White
    }
    val auto = if (look == 1) 20 else 46
    // у тонированных плотность задаёт «Сила покраски»: 0 — как прозрачные, 100 — сочный цвет
    val alpha = if (look == 2) tintedAlpha()
        else (if (prefs.liOpacity >= 0) prefs.liOpacity else auto) / 100f
    val tint = base.copy(alpha = alpha)

    val draw = rememberIconGlassDraw(wall, ::iconCfg)
    // положение читается при отрисовке: при листании страниц ничего не перекомпонуется
    val pos = remember { floatArrayOf(0f, 0f) }
    var tick by remember { mutableIntStateOf(0) }
    Box(
        Modifier.size(size)
            .onGloballyPositioned {
                val sc = IntArray(2); val wc = IntArray(2)
                view.getLocationOnScreen(sc); view.getLocationInWindow(wc)
                val w = it.positionInWindow()
                val nx = w.x + (sc[0] - wc[0]); val ny = w.y + (sc[1] - wc[1])
                if (nx != pos[0] || ny != pos[1]) { pos[0] = nx; pos[1] = ny; tick++ }
            }
            .clip(shape)
            .drawBehind {
                tick
                val m = minOf(this.size.width, this.size.height)
                draw(pos[0], pos[1], m * rounding, m, tint)
            },
        contentAlignment = Alignment.Center
    ) {
        glyph?.let { Image(it.first, app.label, Modifier.fillMaxSize()) }
    }
}

private fun tintedAlpha() = .2f + .72f * tintStrength()

/** Тонированные значки включены и папки должны быть из такого же стекла. */
fun folderTinted() = prefs.folderTint && (glassUi() || prefs.folderGlass || prefs.folderColor == "auto") && iconGlassActive() && prefs.liLook == 2

fun widgetGlassActive() = prefs.glassWidgets && iconGlassActive()

/** Стеклянная плашка под виджетом: вид (обычный, прозрачный, тонированный) тот же, что у значков. */
@Composable
fun WidgetGlass(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val v = (ctx as? MainActivity)?.resume?.intValue ?: 0
    val wall = remember(v, WallSnap.revision) { WallSnap.get(ctx, v) }
    var pos by remember { mutableStateOf(Offset.Zero) }
    val custom = when (prefs.liLook) {
        2 -> null
        1 -> Color.White.copy(alpha = .2f)
        else -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .46f)
    }
    Box(modifier.onGloballyPositioned {
        val sc = IntArray(2); val wc = IntArray(2)
        view.getLocationOnScreen(sc); view.getLocationInWindow(wc)
        pos = it.positionInWindow() + Offset((sc[0] - wc[0]).toFloat(), (sc[1] - wc[1]).toFloat())
    }) {
        if (wall != null && android.os.Build.VERSION.SDK_INT >= 33)
            TintedGlassLayer(Modifier.matchParentSize(), shape, wall, custom) { pos }
        content()
    }
}

/** Док и поиск красятся так же, как папки; обычные настройки папок на них не влияют. */
fun panelsTinted() = prefs.folderTint && iconGlassActive() && prefs.liLook == 2

/** Текст и значки поверх тонированной плашки. */
@Composable
fun tintedOnColor(): Color =
    if (tintStrength() >= .6f && glassTintColor().luminance() > .45f) Color(0xFF15181D) else Color.White

/** Плашка папки, дока или поиска из того же тонированного стекла, что и значки. position — левый верхний угол на экране. */
@RequiresApi(33)
@Composable
fun TintedGlassLayer(
    modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, wall: Bitmap,
    custom: Color? = null, position: () -> Offset
) {
    val draw = rememberIconGlassDraw(wall, ::iconCfg)
    // чуть прозрачнее значков, чтобы значки внутри папки не сливались с ней
    val tint = custom ?: glassTintColor().copy(alpha = tintedAlpha() * .8f)
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(modifier.clip(shape).drawBehind {
        val m = minOf(size.width, size.height)
        if (m <= 0f) return@drawBehind
        val radius = when (val o = shape.createOutline(size, layoutDirection, density)) {
            is androidx.compose.ui.graphics.Outline.Rounded -> o.roundRect.topLeftCornerRadius.x
            is androidx.compose.ui.graphics.Outline.Rectangle -> 0f
            else -> m * .34f
        }
        val p = position()
        draw(p.x, p.y, radius, minOf(m, prefs.iconSize.dp.toPx()), tint)
    })
}

/** Рисует стекло значка с настройками «Жидких иконок»: один код для значков, папок, дока, меню и кнопок. */
private typealias IconGlassDraw = androidx.compose.ui.graphics.drawscope.DrawScope.(Float, Float, Float, Float, Color) -> Unit

/** Набор настроек стекла: у значков свой (модуль CherryPick), у лаунчера свой (раздел Liquid Glass). */
private data class GlassCfg(
    val material: Int, val blur: Int, val frost: Int, val refraction: Int, val edge: Int, val highlight: Int,
    val dispersion: Int, val vibrancy: Int, val saturation: Int, val lightening: Int, val bloom: Int, val spread: Int
)

private fun iconCfg() = GlassCfg(
    prefs.liMaterial, prefs.liBlur, prefs.liFrost, prefs.liRefraction, prefs.liEdge, prefs.liHighlight,
    prefs.liDispersion, prefs.liVibrancy, prefs.liSaturation, prefs.liLightening, prefs.liBloom, prefs.liSpread
)

private fun launcherCfg() = GlassCfg(
    prefs.lgMaterial, prefs.lgBlur, prefs.lgFrost, prefs.lgRefraction, prefs.lgEdge, prefs.lgHighlight,
    prefs.lgDispersion, prefs.lgVibrancy, prefs.lgSaturation, prefs.lgLightening, prefs.lgBloom, prefs.lgSpread
)

fun clockGlass() = liquidSupported() && prefs.lgClock
fun menuGlass() = glassUi() || (liquidSupported() && prefs.lgMenus)

/** Картинка под стеклом с нужной матовостью. */
@Composable
private fun rememberIconBackdrop(wall: Bitmap, c: GlassCfg): Bitmap {
    val dm = LocalContext.current.resources.displayMetrics
    // всё размытие делается один раз заранее; матовость добавляет своё поверх ползунка «Размытие»
    val frost = c.frost.coerceIn(0, 100) / 100f
    val sigma = glassBlurPx(c, dm.density) / 2f + frost * 14f * dm.density
    return if (sigma < .25f || c.material == 2) wall
    else BlurredCopy.get(wall, sigma, dm.widthPixels, dm.heightPixels)
}

private fun glassBlurPx(c: GlassCfg, density: Float) = c.blur * density * if (c.material == 0) .9f else .35f

@RequiresApi(33)
@Composable
private fun rememberIconGlassDraw(wall: Bitmap, cfg: () -> GlassCfg): IconGlassDraw {
    val dm = LocalContext.current.resources.displayMetrics
    val backdrop = rememberIconBackdrop(wall, cfg())
    val wallShader = remember(backdrop) {
        BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { if (backdrop !== wall) filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }
    val matrix = remember { android.graphics.Matrix() }
    return { x, y, radius, unit, tint ->
        val c = cfg()
        val scale = max(dm.widthPixels.toFloat() / backdrop.width, dm.heightPixels.toFloat() / backdrop.height)
        matrix.setScale(scale, scale)
        matrix.postTranslate(
            (dm.widthPixels - backdrop.width * scale) / 2f - x,
            (dm.heightPixels - backdrop.height * scale) / 2f - y,
        )
        wallShader.setLocalMatrix(matrix)
        val shader = IconGlass.shader
        val lens = c.material == 1
        shader.setInputShader("backdrop", wallShader)
        shader.setFloatUniform("useImage", if (c.material != 2) 1f else 0f)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("unit", unit)
        shader.setFloatUniform("band", unit * (.025f + c.edge * .00225f))
        shader.setFloatUniform("amount", if (lens) unit * c.refraction * .0018f else 0f)
        shader.setFloatUniform("light", if (lens) c.highlight * .0035f else 0f)
        shader.setFloatUniform("dispersion", if (lens) c.dispersion * .01f else 0f)
        shader.setFloatUniform("vibrancy", c.vibrancy * .01f)
        shader.setFloatUniform("blur", 0f)
        shader.setFloatUniform("saturation", c.saturation * .01f)
        shader.setFloatUniform("lightening", (c.lightening - 50) * .006f)
        shader.setFloatUniform("bloom", c.bloom * .01f)
        shader.setFloatUniform("spread", density * c.spread * .08f)
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
        IconGlass.paint.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, IconGlass.paint) }
    }
}

/** Подкраска стекла лаунчера: белая, плотность задаёт «Прозрачность». */
private fun panelTint(): Color = Color.White.copy(alpha = 1f - prefs.lgTransp.coerceIn(0, 100) / 100f)

/** Плашка из стекла того же типа, что значки, но со своими настройками. position — левый верхний угол на экране. */
@RequiresApi(33)
@Composable
fun IconGlassLayer(modifier: Modifier, shape: androidx.compose.ui.graphics.Shape, wall: Bitmap, position: () -> Offset) {
    val draw = rememberIconGlassDraw(wall, ::launcherCfg)
    val tint = panelTint()
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(modifier.clip(shape).drawBehind {
        val m = minOf(size.width, size.height)
        if (m <= 0f) return@drawBehind
        val radius = when (val o = shape.createOutline(size, layoutDirection, density)) {
            is androidx.compose.ui.graphics.Outline.Rounded -> o.roundRect.topLeftCornerRadius.x
            is androidx.compose.ui.graphics.Outline.Rectangle -> 0f
            else -> m * .34f
        }
        val p = position()
        draw(p.x, p.y, radius, minOf(m, prefs.iconSize.dp.toPx()), tint)
    })
}

private val wallLumCache = java.util.WeakHashMap<Bitmap, Float>()

/** Цвет текста на стеклянной плашке: на молочном стекле белые буквы не читаются, там они тёмные. */
@Composable
fun iconGlassTextColor(): Color {
    val ctx = LocalContext.current
    val v = (ctx as? MainActivity)?.resume?.intValue ?: 0
    val wall = remember(v, WallSnap.revision) { WallSnap.get(ctx, v) } ?: return Color.White
    var lum = wallLumCache.getOrPut(wall) {
        val small = Bitmap.createScaledBitmap(wall, 16, 16, true).copy(Bitmap.Config.ARGB_8888, false)
        var sum = 0f
        for (x in 0..15) for (y in 0..15) sum += Color(small.getPixel(x, y)).luminance()
        // luminance() линейная, а подмешивается цвет в sRGB
        Math.pow((sum / 256f).toDouble(), 1.0 / 2.2).toFloat()
    }
    val l = (prefs.lgLightening - 50) * .006f
    lum = if (l > 0f) lum + (1f - lum) * l else lum * (1f + l)
    val tint = panelTint()
    lum += (Math.pow(tint.luminance().toDouble(), 1.0 / 2.2).toFloat() - lum) * tint.alpha
    return if (lum > .66f) Color(0xFF15181D) else Color.White
}

/** Часы из стекла значков: буквы — маска, преломление, подкраска и блики как у значков. */
private const val ICON_DIGITS_AGSL = """
uniform shader content;
uniform shader backdrop;
uniform float useImage;
uniform float2 origin;
uniform float2 off;
uniform float scl;
uniform float band;
uniform float amount;
uniform float light;
uniform float dispersion;
uniform float vibrancy;
uniform float blur;
uniform float saturation;
uniform float lightening;
uniform float bloom;
uniform float spread;
uniform float rimPx;
uniform float4 tint;

float3 tap(float2 q) { return float3(backdrop.eval((q - off) / scl).rgb); }

float3 soft(float2 q) {
    if (blur < 0.5) return tap(q);
    float3 sum = tap(q) * 2.0;
    for (int i = 0; i < 12; i++) {
        float a = float(i) * 2.39996;
        float r = blur * sqrt((float(i) + 0.5) / 12.0);
        sum += tap(q + float2(cos(a), sin(a)) * r);
    }
    return sum / 14.0;
}

half4 main(float2 xy) {
    float mask = float(content.eval(xy).a);
    if (mask < 0.004) return half4(0.0);
    float2 g = float2(0.0);
    float inside = 0.0;
    float thin = 0.0;
    for (int i = 0; i < 12; i++) {
        float ang = float(i) * 0.5235988;
        float2 d = float2(cos(ang), sin(ang));
        float far = float(content.eval(xy + d * band).a);
        float near = float(content.eval(xy + d * band * 0.5).a);
        g += d * (far + near);
        inside += far + near;
        thin += float(content.eval(xy + d * rimPx).a);
    }
    float2 n = length(g) > 0.001 ? -normalize(g) : float2(0.0);
    float t = clamp((1.0 - inside / 24.0) * 2.0, 0.0, 1.0);
    float2 at = origin + xy - n * (1.0 - sqrt(max(0.0, 1.0 - t * t))) * amount;
    float3 col = tint.rgb;
    float a = tint.a;
    if (useImage > 0.5) {
        float3 img = soft(at);
        if (dispersion > 0.01) {
            float2 s = n * t * t * amount * 0.22 * dispersion;
            img.r = tap(at + s).r;
            img.b = tap(at - s).b;
        }
        float luma = dot(img, float3(0.2126, 0.7152, 0.0722));
        img = clamp(mix(float3(luma), img, vibrancy * saturation), 0.0, 1.0);
        img = lightening > 0.0 ? mix(img, float3(1.0), lightening) : img * (1.0 + lightening);
        if (bloom > 0.0) {
            float3 halo = max(tap(at + float2(spread, spread)), tap(at - float2(spread, spread)));
            float lift = smoothstep(0.44, 0.89, dot(halo, float3(0.2126, 0.7152, 0.0722)));
            img += (1.0 - img) * lift * bloom;
        }
        col = mix(img, tint.rgb, tint.a);
        a = 1.0;
    }
    float side = abs(dot(n, float2(0.7071, 0.7071)));
    float rim = clamp((1.0 - thin / 12.0) * 2.2, 0.0, 1.0);
    float shine = clamp(side * rim * light, 0.0, 1.0);
    col = mix(col, float3(1.0), shine);
    a = max(a, shine);
    return half4(half3(col * a * mask), half(a * mask));
}
"""

/** Превращает белые цифры под этим модификатором в стекло значков. */
@RequiresApi(33)
@Composable
fun Modifier.iconGlassDigits(): Modifier {
    val ctx = LocalContext.current
    val view = LocalView.current
    val v = (ctx as? MainActivity)?.resume?.intValue ?: 0
    val wall = remember(v, WallSnap.revision) { WallSnap.get(ctx, v) } ?: return this
    val backdrop = rememberIconBackdrop(wall, launcherCfg())
    val back = remember(backdrop) { BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    val shader = remember { RuntimeShader(ICON_DIGITS_AGSL) }
    val tint = panelTint()
    var pos by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned {
        val sc = IntArray(2); val wc = IntArray(2)
        view.getLocationOnScreen(sc); view.getLocationInWindow(wc)
        pos = it.positionInWindow() + Offset((sc[0] - wc[0]).toFloat(), (sc[1] - wc[1]).toFloat())
    }.graphicsLayer {
        val dm = ctx.resources.displayMetrics
        val scale = max(dm.widthPixels.toFloat() / backdrop.width, dm.heightPixels.toFloat() / backdrop.height)
        val unit = prefs.iconSize * density
        val c = launcherCfg()
        val lens = c.material == 1
        shader.setInputShader("backdrop", back)
        shader.setFloatUniform("useImage", if (c.material != 2) 1f else 0f)
        shader.setFloatUniform("origin", pos.x, pos.y)
        shader.setFloatUniform("off", (dm.widthPixels - backdrop.width * scale) / 2f, (dm.heightPixels - backdrop.height * scale) / 2f)
        shader.setFloatUniform("scl", scale)
        // штрихи цифр тоньше значка, поэтому кромка ограничена
        shader.setFloatUniform("band", (unit * (.025f + c.edge * .00225f)).coerceIn(2f * density, 14f * density))
        shader.setFloatUniform("amount", if (lens) unit * c.refraction * .0018f else 0f)
        shader.setFloatUniform("light", if (lens) c.highlight * .0035f else 0f)
        shader.setFloatUniform("dispersion", if (lens) c.dispersion * .01f else 0f)
        shader.setFloatUniform("vibrancy", c.vibrancy * .01f)
        shader.setFloatUniform("blur", 0f)
        shader.setFloatUniform("saturation", c.saturation * .01f)
        shader.setFloatUniform("lightening", (c.lightening - 50) * .006f)
        shader.setFloatUniform("bloom", c.bloom * .01f)
        shader.setFloatUniform("spread", density * c.spread * .08f)
        shader.setFloatUniform("rimPx", max(1f, unit * .025f))
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue, tint.alpha)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}
