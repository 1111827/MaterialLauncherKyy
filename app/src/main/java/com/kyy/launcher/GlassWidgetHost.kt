package com.kyy.launcher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.RemoteViews

/** Хост, у виджетов которого можно убрать собственную подложку, чтобы сквозь них было видно стекло. */
class GlassWidgetHost(context: Context, hostId: Int) : AppWidgetHost(context, hostId) {
    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        GlassHostView(context)
}

class GlassHostView(context: Context) : AppWidgetHostView(context) {
    private val removed = java.util.WeakHashMap<View, Drawable>()

    var clear = false
        set(value) { field = value; apply() }

    /**
     * Системный отступ вокруг виджета: нужен только под стеклянную обводку, без стекла виджет занимает всё место.
     * Возвращает, на сколько dp увеличить заявленный размер: updateAppWidgetSize сам вычитает этот отступ.
     */
    fun setFrame(framed: Boolean): Pair<Int, Int> {
        val p = android.graphics.Rect()
        appWidgetInfo?.provider?.let { getDefaultPaddingForWidget(context, it, p) }
        if (framed) setPadding(p.left, p.top, p.right, p.bottom) else setPadding(0, 0, 0, 0)
        if (framed) return 0 to 0
        val d = resources.displayMetrics.density
        return ((p.left + p.right) / d).toInt() to ((p.top + p.bottom) / d).toInt()
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        super.updateAppWidget(remoteViews)
        apply()
    }

    private fun apply() {
        if (!clear) {
            removed.forEach { (view, bg) -> view.background = bg }
            removed.clear()
            return
        }
        // подложка бывает у корня, у вложенных в него «обёрток» или у элемента @android:id/background
        var v: View? = getChildAt(0)
        while (v != null) {
            strip(v)
            v = (v as? ViewGroup)?.takeIf { it.childCount == 1 }?.getChildAt(0)
        }
        findViewById<View>(android.R.id.background)?.let { strip(it) }
    }

    private fun strip(view: View) {
        val bg = view.background ?: return
        removed[view] = bg
        view.background = null
    }
}
