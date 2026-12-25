package smallthingz.ui.reverb

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReverbBrowserDisclosureHostTest {
    @Test fun repositoryRebindKeepsExistingFieldsAndSingleOperationSurface() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = owner.get()
            val repository = ReverbRepositoryFields(activity, ReverbDesign.theme(activity, false))
            val fields = View(activity)
            val authentication = View(activity)
            val automatic = View(activity)
            repository.bindFields(fields, authentication, automatic)
            val actions = repository.getChildAt(3) as android.widget.LinearLayout
            repository.addOperation(View(activity))
            repository.bindFields(fields, authentication, automatic)
            assertEquals(4, repository.childCount)
            assertSame(fields, repository.getChildAt(0))
            assertSame(authentication, repository.getChildAt(1))
            assertSame(automatic, repository.getChildAt(2))
            assertSame(actions, repository.getChildAt(3))
            assertEquals(0, actions.childCount)
        } finally {
            owner.pause().stop().destroy()
        }
    }

    @Test fun repeatSelectorKeepsParentAndRejectsForeignFieldBeforeReplacing() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = owner.get()
            val panel = ReverbBrowserPanelSettings(activity, ReverbDesign.theme(activity, false),
                "Settings", "Back", "Undo", "Apply")
            activity.setContentView(panel)
            val first = View(activity).apply { isFocusableInTouchMode = true }
            panel.setSelector(first)
            val firstParent = first.parent
            val surface = panel.getChildAt(1)
            assertTrue(first.requestFocus())
            panel.setSelector(first)
            assertSame(firstParent, first.parent)
            assertSame(surface, panel.getChildAt(1))
            assertTrue(first.hasFocus())
            val foreignParent = FrameLayout(activity)
            val foreign = View(activity)
            foreignParent.addView(foreign)
            assertTrue(runCatching { panel.setSelector(foreign) }.exceptionOrNull() is IllegalArgumentException)
            assertSame(surface, panel.getChildAt(1))
            assertTrue(first.hasFocus())
            val second = View(activity)
            panel.setSelector(second)
            assertEquals(null, first.parent)
            assertTrue(second.parent != null)
            assertEquals(3, panel.childCount)
            panel.setSelector(first) // Retired field can be deliberately reused.
            assertEquals(null, second.parent)
            assertTrue(first.parent != null)
        } finally {
            owner.pause().stop().destroy()
        }
    }

    @Test fun repeatIncidentsRebindKeepsOneActionAndUpdatesLabel() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = owner.get()
            val pane = ReverbBrowserAppsPane(activity, ReverbDesign.theme(activity, false),
                "Apps", "Back") {}
            activity.setContentView(pane)
            fun incidentActions(view: View): List<ReverbToolbarActionView> =
                if (view is ReverbToolbarActionView &&
                    view.accessibilityAction.tooltipText?.toString() in listOf("Incidents", "New incidents")) {
                    listOf(view)
                } else if (view is ViewGroup) (0 until view.childCount).flatMap {
                    incidentActions(view.getChildAt(it))
                } else emptyList()
            pane.showIncidents("Incidents", false) {}
            val first = incidentActions(pane).single()
            pane.showIncidents("New incidents", true) {}
            assertSame(first, incidentActions(pane).single())
            assertEquals("New incidents", first.accessibilityAction.tooltipText.toString())
            pane.close()
        } finally {
            owner.pause().stop().destroy()
        }
    }

    @Test fun bottomDisclosureFollowsEndOnlyWhenPreviouslyAtEnd() {
        val owner = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = owner.get()
            val host = FrameLayout(activity)
            val scroll = ReverbBrowserChromeControlsScroll(activity, ReverbDesign.theme(activity, false))
            scroll.setPadding(0, 7, 0, 11)
            val content = View(activity).apply { minimumHeight = 1000 }
            val childParams = FrameLayout.LayoutParams(-1, 1000).apply { topMargin = 13; bottomMargin = 17 }
            scroll.addView(content, childParams)
            host.addView(scroll, FrameLayout.LayoutParams(-1, -1))
            activity.setContentView(host)
            fun layout(height: Int) {
                host.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                host.layout(0, 0, 320, height)
            }
            fun range() = (content.height + childParams.topMargin + childParams.bottomMargin -
                (scroll.height - scroll.paddingTop - scroll.paddingBottom)).coerceAtLeast(0)
            scroll.showBrowserDisclosure(true, true)
            layout(600)
            assertEquals(Gravity.BOTTOM, (scroll.layoutParams as FrameLayout.LayoutParams).gravity)
            val old = range()
            scroll.scrollTo(0, old)
            assertEquals(old, scroll.scrollY)
            layout(450)
            assertTrue(range() > old)
            assertEquals(range(), scroll.scrollY)
            scroll.scrollTo(0, 100)
            layout(350)
            assertEquals(100, scroll.scrollY)
            scroll.showBrowserDisclosure(true)
            layout(450)
            assertEquals(Gravity.TOP, (scroll.layoutParams as FrameLayout.LayoutParams).gravity)
        } finally {
            owner.pause().stop().destroy()
        }
    }
}
