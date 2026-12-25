package smallthingz.ui.zfm

import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.components.NativeSettingsRowStyle
import kotlin.math.roundToInt

/** Compile-only candidate under current execution holds; no device result is claimed. */
@RunWith(AndroidJUnit4::class)
class ZfmCollectionOptionsGroupIntegrationTest {
    @Test fun fullWidthRowsReserveTheirGlyphAndWrapAtNarrowLargeFontInBothDirections() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val base = InstrumentationRegistry.getInstrumentation().targetContext
            for ((width, font) in listOf(360 to 1f, 240 to 2f)) {
                val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                    densityDpi = 160
                    fontScale = font
                })
                val theme = ZfmTheme.resolve(context, dark = true)
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    val actions = listOf("Show files as list", "Refresh", "Browse files").map { label ->
                        ZfmCollectionOptionsGroup.action(context, theme, label, ColorDrawable(theme.ink)) {}
                    }
                    val group = ZfmCollectionOptionsGroup(context, theme, actions).apply {
                        layoutDirection = direction
                    }
                    try {
                        group.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                        group.layout(0, 0, group.measuredWidth, group.measuredHeight)
                        if (font > 1f) {
                            assertTrue("The narrow large-font label must wrap instead of clipping",
                                actions.first().label.height > actions[1].label.height)
                        }
                        var previousBottom = 0
                        actions.forEach { action ->
                            val bounds = Rect(0, 0, action.width, action.height)
                            group.offsetDescendantRectToMyCoords(action, bounds)
                            assertEquals(width, action.width)
                            assertTrue(action.height >= NativeSettingsRowStyle().minHeightDp.roundToInt())
                            assertTrue(bounds.top >= previousBottom)
                            assertTrue(bounds.bottom <= group.height)
                            previousBottom = bounds.bottom
                            val label = Rect(0, 0, action.label.width, action.label.height)
                            action.offsetDescendantRectToMyCoords(action.label, label)
                            val metrics = NativeSettingsRowStyle()
                            val leading = (metrics.horizontalPaddingDp + metrics.iconSizeDp + metrics.gapDp).roundToInt()
                            if (direction == View.LAYOUT_DIRECTION_LTR) assertTrue(label.left >= leading)
                            else assertTrue(action.width - label.right >= leading)
                            assertTrue(label.top >= 0 && label.bottom <= action.height)
                            assertTrue(label.left >= 0 && label.right <= action.width)
                            assertTrue(action.label.height > 0)
                        }
                    } finally {
                        group.releaseRows()
                        actions.forEach { it.close() }
                    }
                }
            }
        }
    }

    @Test fun themeBindingRetainsInputIdentityAndReleaseDetachesRowsForTheNextOwner() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val theme = ZfmTheme.resolve(context, dark = true)
            val action = ZfmCollectionOptionsGroup.action(context, theme, "Refresh", ColorDrawable(theme.ink)) {}
            action.isEnabled = false
            assertFalse(action.isEnabled)
            val label = action.label
            val endpoint = action.nativeClickEndpoint
            var searches = 0
            val first = ZfmCollectionOptionsGroup(context, theme, listOf(action)) { searches++ }
            try {
                assertFalse("Group construction must preserve disabled state", action.isEnabled)
                first.focusSearch(action, View.FOCUS_FORWARD)
                assertTrue(searches > 0)
                first.bindTheme(ZfmTheme.resolve(context, dark = false))
                assertFalse("Theme binding must preserve disabled state", action.isEnabled)
                assertSame(label, action.label)
                assertSame(endpoint, action.nativeClickEndpoint)
                assertEquals(listOf(action), first.releaseRows())
                assertNull(action.parent)
                assertTrue(first.releaseRows().isEmpty())
                val before = searches
                first.focusSearch(action, View.FOCUS_FORWARD)
                assertEquals(before, searches)
                val second = ZfmCollectionOptionsGroup(context, theme, listOf(action))
                second.releaseRows()
                assertNull(action.parent)
            } finally {
                first.releaseRows()
                action.close()
            }
        }
    }
}
