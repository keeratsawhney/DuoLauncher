package com.jake.duolauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.graphics.drawable.toBitmap
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal data class IconPackInfo(val packageName: String, val label: String)

private val ICON_PACK_ACTIONS = listOf(
    "org.adw.launcher.THEMES",
    "com.novalauncher.THEME",
    "com.teslacoilsw.launcher.THEME",
    "com.gau.go.launcherex.theme",
    "com.anddoes.launcher.THEME",
)

/** Lists installed ADW/Nova-compatible icon packs, the format almost every Play Store pack ships. */
internal fun installedIconPacks(context: Context): List<IconPackInfo> {
    val pm = context.packageManager
    return ICON_PACK_ACTIONS.flatMap { action ->
        runCatching { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
    }.map { it.activityInfo.packageName }
        .distinct()
        .mapNotNull { pkg ->
            runCatching { IconPackInfo(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()) }.getOrNull()
        }
        .sortedBy { it.label.lowercase() }
}

/**
 * Parsed appfilter.xml from one icon pack. Themed apps get the pack's own drawable; unthemed apps
 * are fitted onto the pack's iconback/iconmask/iconupon frame when the pack defines one.
 */
internal class IconPack private constructor(
    val packageName: String,
    private val resources: Resources,
    private val drawables: Map<String, String>,
    private val backs: List<String>,
    private val mask: String?,
    private val upon: String?,
    private val scale: Float,
) {
    fun themedIcon(component: ComponentName, density: Int): Drawable? {
        val name = drawables["ComponentInfo{${component.flattenToString()}}"]
            ?: drawables["ComponentInfo{${component.flattenToShortString()}}"]
            ?: drawables["pkg:${component.packageName}"]
            ?: return null
        return drawable(name, density)
    }

    /** Places an original icon on the pack's frame, or returns null when the pack has none. */
    fun framedIcon(original: Drawable, component: ComponentName, density: Int): Drawable? {
        if (backs.isEmpty() && mask == null && upon == null) return null
        val size = 192
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val inner = (size * scale).toInt().coerceIn(1, size)
        val offset = (size - inner) / 2
        val source = original.toBitmap(inner, inner)
        canvas.drawBitmap(source, null, Rect(offset, offset, offset + inner, offset + inner), null)
        mask?.let { drawable(it, density) }?.let { maskDrawable ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
            canvas.drawBitmap(maskDrawable.toBitmap(size, size), 0f, 0f, paint)
        }
        backs.takeIf { it.isNotEmpty() }?.let { list ->
            val pick = list[Math.floorMod(component.hashCode(), list.size)]
            drawable(pick, density)?.let { back ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER) }
                canvas.drawBitmap(back.toBitmap(size, size), 0f, 0f, paint)
            }
        }
        upon?.let { drawable(it, density) }?.let { canvas.drawBitmap(it.toBitmap(size, size), 0f, 0f, null) }
        return BitmapDrawable(resources, result)
    }

    private fun drawable(name: String, density: Int): Drawable? = runCatching {
        @Suppress("DiscouragedApi")
        val id = resources.getIdentifier(name, "drawable", packageName)
        if (id == 0) null else resources.getDrawableForDensity(id, density, null)
    }.getOrNull()

    companion object {
        fun load(context: Context, packageName: String): IconPack? = runCatching {
            val pm = context.packageManager
            val resources = pm.getResourcesForApplication(packageName)
            val drawables = HashMap<String, String>()
            val backs = mutableListOf<String>()
            var mask: String? = null
            var upon: String? = null
            var scale = 1f
            @Suppress("DiscouragedApi")
            val xmlId = resources.getIdentifier("appfilter", "xml", packageName)
            val parser: XmlPullParser = if (xmlId != 0) resources.getXml(xmlId) else {
                val stream = context.createPackageContext(packageName, 0).assets.open("appfilter.xml")
                XmlPullParserFactory.newInstance().newPullParser().apply { setInput(stream, "UTF-8") }
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) when (parser.name) {
                    "item" -> {
                        val component = parser.getAttributeValue(null, "component")
                        val drawable = parser.getAttributeValue(null, "drawable")
                        if (!component.isNullOrBlank() && !drawable.isNullOrBlank()) {
                            drawables.putIfAbsent(component.trim(), drawable.trim())
                            // Also index by package so activity renames keep their themed icon.
                            component.trim().removePrefix("ComponentInfo{").substringBefore('/').takeIf { it.isNotBlank() }
                                ?.let { drawables.putIfAbsent("pkg:$it", drawable.trim()) }
                        }
                    }
                    "iconback" -> for (i in 0 until parser.attributeCount) {
                        if (parser.getAttributeName(i).startsWith("img")) backs += parser.getAttributeValue(i)
                    }
                    "iconmask" -> mask = parser.getAttributeValue(null, "img1") ?: mask
                    "iconupon" -> upon = parser.getAttributeValue(null, "img1") ?: upon
                    "scale" -> scale = parser.getAttributeValue(null, "factor")?.toFloatOrNull()?.coerceIn(.2f, 1f) ?: scale
                }
                event = parser.next()
            }
            IconPack(packageName, resources, drawables, backs, mask, upon, scale)
        }.getOrNull()
    }
}
