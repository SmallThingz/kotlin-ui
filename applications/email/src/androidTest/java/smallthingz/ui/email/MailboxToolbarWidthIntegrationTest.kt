package smallthingz.ui.email

import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import smallthingz.ui.R
import smallthingz.ui.components.NativeTopBarAction

@RunWith(AndroidJUnit4::class)
class MailboxToolbarWidthIntegrationTest {
    @Test fun searchSortAndOverflowUseActualMeasuredWidth() = checkToolbar()

    @Test fun largeTextReservesFolderSpaceInRtl() =
        checkToolbar(fontScale = 2f, direction = View.LAYOUT_DIRECTION_RTL)

    @Test fun hiddenSearchLeavesTheSingleSlotForSort() = checkToolbar(showSearch = false)

    private fun checkToolbar(
        fontScale: Float = 1f,
        direction: Int = View.LAYOUT_DIRECTION_LTR,
        showSearch: Boolean = true,
    ) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val base = instrumentation.targetContext
            val config = Configuration(base.resources.configuration)
            config.fontScale = fontScale
            val context = base.createConfigurationContext(config)
            val density = context.resources.displayMetrics.density
            fun px(dp: Int) = (dp * density).roundToInt()
            val toolbar = NativeMailToolbar(context)
            toolbar.layoutDirection = direction
            toolbar.setFolderClickListener { }
            toolbar.setHeading("Inbox", "account")
            toolbar.navigationIcon = ColorDrawable(android.graphics.Color.WHITE)
            toolbar.navigationContentDescription = "Accounts"
            toolbar.setNavigationOnClickListener { }
            val search = NativeSearchView(context).apply { queryHint = "Search this page" }
            toolbar.menu.add(0, 99, 0, "Search").apply {
                icon = ColorDrawable(android.graphics.Color.WHITE)
                actionView = search
                isVisible = showSearch
                setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
            }
            toolbar.menu.add(0, 100, 0, "Sort this page").apply {
                icon = ColorDrawable(android.graphics.Color.WHITE)
                setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            }
            toolbar.menu.add(0, R.id.home_settings, 1, "Settings")
            toolbar.setMailboxActions(99, 100)
            val overflow = context.getString(R.string.mailbox_actions_title)
            fun visibleLabels(root: View, wanted: String): List<Rect> {
                if (root.visibility != View.VISIBLE) return emptyList()
                val matches = mutableListOf<Rect>()
                if (root.contentDescription?.toString() == wanted && root.width > 0 && root.height > 0) {
                    // The description belongs to the glyph. Check its actual input wrapper.
                    var target = root
                    while (target !is NativeTopBarAction && target !== toolbar) {
                        target = target.parent as View
                    }
                    assertTrue("No action for $wanted", target is NativeTopBarAction)
                    val rect = Rect(0, 0, target.width, target.height)
                    toolbar.offsetDescendantRectToMyCoords(target, rect)
                    matches += rect
                }
                if (root is ViewGroup) for (i in 0 until root.childCount) matches += visibleLabels(root.getChildAt(i), wanted)
                return matches
            }
            fun measure(widthDp: Int) {
                toolbar.measure(View.MeasureSpec.makeMeasureSpec(px(widthDp), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(px(96), View.MeasureSpec.AT_MOST))
                toolbar.layout(0, 0, toolbar.measuredWidth, toolbar.measuredHeight)
            }
            // Widths straddle the one- and two-action breakpoints at both scales.
            for (width in listOf(320, 360, 280, 256, 224, 170, 320)) {
                measure(width)
                val s = visibleLabels(toolbar, "Search this page")
                val sort = visibleLabels(toolbar, "Sort this page")
                val more = visibleLabels(toolbar, overflow)
                val account = visibleLabels(toolbar, "Accounts").single()
                val folder = toolbar.folderAnchor
                val heading = Rect(0, 0, folder.width, folder.height)
                toolbar.offsetDescendantRectToMyCoords(folder, heading)
                assertTrue(folder.isClickable && folder.isFocusable)
                assertTrue(folder.contentDescription.toString().contains("Inbox"))
                val large = fontScale > 1f
                val one = width >= (if (large) 256 else 224)
                val two = width >= (if (large) 320 else 280)
                assertEquals("one overflow at ${width}dp", 1, more.size)
                assertEquals("search at ${width}dp", if (one && showSearch) 1 else 0, s.size)
                assertEquals("sort at ${width}dp", if (two || (one && !showSearch)) 1 else 0, sort.size)
                val targets = listOf(account, heading) + s + sort + more
                assertTrue("touch bounds at ${width}dp", targets.all {
                    it.width() >= px(48) && it.height() >= px(48) &&
                        it.left >= 0 && it.right <= toolbar.width && it.top >= 0 && it.bottom <= toolbar.height
                })
                if (one) assertTrue(heading.width() >= px(if (large) 96 else 64))
                assertTrue("order at ${width}dp", targets.zipWithNext().all { (a, b) ->
                    if (direction == View.LAYOUT_DIRECTION_RTL) b.right <= a.left else a.right <= b.left
                })
                assertTrue(visibleLabels(toolbar, "Settings").isEmpty())
            }
            toolbar.close()
        }
    }
}
