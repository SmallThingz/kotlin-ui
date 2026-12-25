package smallthingz.ui.zfm

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Space
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeChip
import smallthingz.ui.components.NativeScreenSpacing
import smallthingz.ui.components.applicationGrid
import smallthingz.ui.reverb.ReverbDesign
import java.util.Locale

/** Host-native view contracts using the existing Robolectric setup; not physical acceptance. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ZfmHomeCategoryTileHostTest {
    private val labels = listOf("Images", "Videos", "Audio", "Document files", "Archives", "APK",
        "Files in Download", "Large files")

    private fun context(fontScale: Float = 1f, rtl: Boolean = false): Context {
        val base = RuntimeEnvironment.getApplication()
        return base.createConfigurationContext(Configuration(base.resources.configuration).apply {
            densityDpi = 160
            this.fontScale = fontScale
            setLayoutDirection(if (rtl) Locale("ar") else Locale.ENGLISH)
        })
    }

    private fun layout(view: View, width: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun theme(context: Context) = ZfmTheme.resolve(context, dark = false, appearance = ReverbDesign.appearance)

    @Test fun compactModeUsesFourThenTwoThenOneColumnWithoutReplacingActions() {
        withHost { activity ->
            val context = context()
            val theme = theme(context)
            var callbacks = 0
            val grid = ZfmHomeCategoryGrid(context, compactTiles = true)
            val tiles = labels.map { label ->
                ZfmHomeCategoryTile.create(context, theme, label, ColorDrawable(Color.RED)) { callbacks++ }
                    .also(grid::addView)
            }
            try {
                activity.setContentView(grid)
                layout(grid, 360)
                assertEquals(4, grid.columnCount)
                assertEquals(2, tiles.map { it.top }.distinct().size)
                assertTrue(grid.height < 4 * 56)
                assertCompactRowSpacing(grid, tiles)
                layout(grid, 160)
                assertEquals(2, grid.columnCount)
                assertCompactRowSpacing(grid, tiles)
                layout(grid, 127)
                assertEquals(1, grid.columnCount)
                assertCompactRowSpacing(grid, tiles)
                layout(grid, 360)
                tiles.drop(4).forEach { it.visibility = View.GONE }
                layout(grid, 360)
                assertCompactRowSpacing(grid, tiles)
                tiles.drop(4).forEach { it.visibility = View.VISIBLE }
                layout(grid, 360)
                assertCompactRowSpacing(grid, tiles)
                tiles.forEachIndexed { index, tile -> assertSame(tile, grid.getChildAt(index)) }
                assertEquals("Measurement must never activate a category", 0, callbacks)
                assertTrue(tiles[0].performClick())
                assertEquals("One Button callback, no parallel check listener", 1, callbacks)

                val legacy = ZfmHomeCategoryGrid(context)
                repeat(8) { legacy.addView(Space(context).apply { minimumHeight = 48 }) }
                layout(legacy, 360)
                assertEquals("Legacy/default mode retains 168dp sizing and two-column limit", 2, legacy.columnCount)
            } finally { tiles.forEach(NativeChip::close) }
        }
    }

    @Test fun scaledTypeTradesColumnsForRoomAndTwoArabicLinesGrowNaturally() {
        withHost { activity ->
            val context = context(fontScale = 2f, rtl = true)
            val theme = theme(context)
            val grid = ZfmHomeCategoryGrid(context, compactTiles = true)
            val tiles = labels.map { label ->
                ZfmHomeCategoryTile.create(context, theme, label, ColorDrawable(Color.RED)) {}.also(grid::addView)
            }
            val arabic = ZfmHomeCategoryTile.create(context, theme, "ملفات\nكبيرة", ColorDrawable(Color.BLUE)) {}
            try {
                activity.setContentView(grid)
                layout(grid, 360)
                assertEquals(2, grid.columnCount)
                assertCompactRowSpacing(grid, tiles)
                activity.setContentView(arabic)
                layout(arabic, 180)
                assertEquals(2, arabic.layout.lineCount)
                assertNull(arabic.ellipsize)
                assertTrue("Both real fallback-font lines fit below the icon",
                    arabic.height >= arabic.compoundPaddingTop + arabic.layout.height + arabic.compoundPaddingBottom)
                assertTrue(arabic.height >= theme.buttons.text.minimumTouchTargetDp)
                assertEquals(2, arabic.maxLines)
                assertEquals(1, arabic.minLines)
            } finally {
                tiles.forEach(NativeChip::close)
                arabic.close()
            }
        }
    }

    @Test fun layoutMirrorsColumnsButPreservesBottomFirstAndDeclaredChildOrder() {
        withHost { activity ->
            for (rtl in listOf(false, true)) for (bottomFirst in listOf(false, true)) {
                val context = context(rtl = rtl)
                val grid = ZfmHomeCategoryGrid(context, compactTiles = true).apply {
                    layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    bindDirection(bottomFirst)
                }
                val tiles = labels.map { label ->
                    ZfmHomeCategoryTile.create(context, theme(context), label, ColorDrawable(Color.RED)) {}.also(grid::addView)
                }
                try {
                    activity.setContentView(grid)
                    layout(grid, 360)
                    assertEquals(4, grid.columnCount)
                    tiles.forEachIndexed { index, tile -> assertSame(tile, grid.getChildAt(index)) }
                    val expectedDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                    assertTrue("Active category context must match ZFM's RTL-capable manifest",
                        context.applicationInfo.flags and ApplicationInfo.FLAG_SUPPORTS_RTL != 0)
                    assertEquals("Explicit grid direction must resolve before checking physical columns",
                        expectedDirection, grid.layoutDirection)
                    tiles.forEach { tile -> assertEquals("A category inherits its grid direction",
                        expectedDirection, tile.layoutDirection) }
                    println("HOME_CATEGORY_DIRECTION rtl=$rtl bottomFirst=$bottomFirst " +
                        "grid=${grid.layoutDirection} children=${tiles.map { it.layoutDirection }} " +
                        "bounds=${tiles.map { "${it.left}..${it.right},${it.top}..${it.bottom}" }}")
                    if (rtl) assertTrue(tiles[0].left >= tiles[1].right)
                    else assertTrue(tiles[1].left >= tiles[0].right)
                    if (bottomFirst) assertTrue(tiles[0].top >= tiles[4].bottom)
                    else assertTrue(tiles[4].top >= tiles[0].bottom)
                    assertCompactRowSpacing(grid, tiles)
                    assertEquals("Reflow cannot select an action", 0, tiles.count { it.isSelected || it.isChecked })
                } finally { tiles.forEach(NativeChip::close) }
            }
        }
    }

    @Test fun oneNativeButtonOneIconAndUncheckableAccessibilityUseCommonRecipe() {
        withHost { activity ->
            val context = context()
            val theme = theme(context)
            val recipe = theme.appearance.applicationGrid
            var calls = 0
            val tile = ZfmHomeCategoryTile.create(context, theme, "Images", ColorDrawable(Color.RED)) { calls++ }
            try {
                activity.setContentView(tile)
                layout(tile, 90)
                assertEquals(recipe.choiceStyle.textStyle, tile.choiceStyle.textStyle)
                assertEquals(recipe.iconSizeDp, tile.choiceStyle.iconSizeDp, 0f)
                assertEquals(recipe.iconLabelGapDp, tile.choiceStyle.iconGapDp, 0f)
                assertEquals(theme.buttons.text.minimumTouchTargetDp.toFloat(), tile.choiceStyle.minHeightDp, 0f)
                assertTrue(tile.width >= 48 && tile.height >= 48)
                assertNull(tile.buttonDrawable)
                assertEquals(1, tile.compoundDrawablesRelative.count { it != null })
                assertNotNull(tile.compoundDrawablesRelative[1])
                fun assertButton() {
                    val info = tile.createAccessibilityNodeInfo()
                    try {
                        assertEquals("android.widget.Button", info.className)
                        assertEquals("Images", info.text.toString())
                        assertFalse(info.isCheckable)
                        assertFalse(info.isChecked)
                        assertFalse(info.isSelected)
                        assertFalse(info.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SELECT ||
                            it.id == AccessibilityNodeInfo.ACTION_CLEAR_SELECTION })
                    } finally { info.recycle() }
                }
                assertButton()
                assertTrue(tile.isAttachedToWindow)
                assertTrue(tile.hasWindowFocus())
                assertTrue(tile.isFocusable)
                assertTrue(tile.requestFocusFromTouch())
                assertFalse(tile.isInTouchMode)
                assertSame(tile, tile.rootView.findFocus())
                tile.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
                tile.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
                assertEquals("Directional keyboard navigation is not category activation", 0, calls)
                assertTrue(tile.requestFocus())
                tile.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
                tile.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
                assertEquals("One callback for keyboard activation", 1, calls)
                assertTrue(tile.performClick())
                assertEquals(2, calls)
                assertTrue(tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
                assertEquals("One callback per native accessibility click", 3, calls)
                assertFalse(tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                assertEquals(3, calls)
                assertButton()
                tile.bindButton("Images", selected = false, enabled = false)
                assertFalse(tile.performClick())
                assertEquals(3, calls)
            } finally { tile.close() }
        }
    }

    private fun assertCompactRowSpacing(grid: ZfmHomeCategoryGrid, tiles: List<View>) {
        val rows = tiles.chunked(grid.columnCount)
            .map { row -> row.filter { it.visibility != View.GONE } }
            .filter { it.isNotEmpty() }
            .sortedBy { row -> row.minOf { it.top } }
        assertEquals(grid.paddingTop, rows.first().minOf { it.top })
        rows.zipWithNext().forEach { (upper, lower) ->
            assertEquals(NativeScreenSpacing.CONTROL_GAP_DP,
                lower.minOf { it.top } - upper.maxOf { it.bottom })
        }
        assertEquals(grid.height - grid.paddingBottom, rows.last().maxOf { it.bottom })
    }

    private fun withHost(block: (Activity) -> Unit) {
        val applicationInfo = RuntimeEnvironment.getApplication().applicationInfo
        val originalFlags = applicationInfo.flags
        // The actual ZFM app opts in. This library's unit-test manifest does not.
        applicationInfo.flags = originalFlags or ApplicationInfo.FLAG_SUPPORTS_RTL
        try {
            val controller = Robolectric.buildActivity(Activity::class.java)
            try {
                controller.setup().visible().windowFocusChanged(true)
                val activity = controller.get()
                assertTrue("Host matches ZFM's supportsRtl manifest",
                    activity.applicationInfo.flags and ApplicationInfo.FLAG_SUPPORTS_RTL != 0)
                println("HOME_HOST_RTL originalSupportsRtl=" +
                    "${originalFlags and ApplicationInfo.FLAG_SUPPORTS_RTL != 0} " +
                    "activeSupportsRtl=${activity.applicationInfo.flags and ApplicationInfo.FLAG_SUPPORTS_RTL != 0} " +
                    "targetSdk=${activity.applicationInfo.targetSdkVersion}")
                block(activity)
            } finally { controller.pause().stop().destroy() }
        } finally { applicationInfo.flags = originalFlags }
    }
}
