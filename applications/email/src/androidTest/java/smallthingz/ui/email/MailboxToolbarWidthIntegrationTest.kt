package smallthingz.ui.email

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

@RunWith(AndroidJUnit4::class)
class MailboxToolbarWidthIntegrationTest {
    @Test fun searchSortAndOverflowUseActualMeasuredWidth() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val density = context.resources.displayMetrics.density
            fun px(dp: Int) = (dp * density).roundToInt()
            val toolbar = NativeMailToolbar(context)
            toolbar.layoutDirection = View.LAYOUT_DIRECTION_LTR
            toolbar.setHeading("Inbox", "account")
            toolbar.navigationIcon = ColorDrawable(android.graphics.Color.WHITE)
            toolbar.navigationContentDescription = "Accounts"
            toolbar.setNavigationOnClickListener { }
            val search = NativeSearchView(context).apply { queryHint = "Search this page" }
            toolbar.menu.add(0, 99, 0, "Search").apply {
                icon = ColorDrawable(android.graphics.Color.WHITE)
                actionView = search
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
                    val rect = Rect(0, 0, root.width, root.height)
                    toolbar.offsetDescendantRectToMyCoords(root, rect)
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
            for (width in listOf(320, 360, 224, 170, 320)) {
                measure(width)
                val s = visibleLabels(toolbar, "Search this page")
                val sort = visibleLabels(toolbar, "Sort this page")
                val more = visibleLabels(toolbar, overflow)
                assertEquals("one overflow at ${width}dp", 1, more.size)
                assertEquals("search at ${width}dp", if (width >= 224) 1 else 0, s.size)
                assertEquals("sort at ${width}dp", if (width >= 320) 1 else 0, sort.size)
                val actions = s + sort + more
                assertTrue(actions.all { it.left >= 0 && it.right <= toolbar.width })
                assertTrue(actions.zipWithNext().all { (a, b) -> a.right <= b.left })
                assertTrue(visibleLabels(toolbar, "Settings").isEmpty())
            }
            toolbar.close()
        }
    }
}
