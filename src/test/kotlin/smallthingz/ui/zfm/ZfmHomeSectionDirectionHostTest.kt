package smallthingz.ui.zfm

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.configureNativeFocusParking
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w393dp-h873dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ZfmHomeSectionDirectionHostTest {
    @Test fun directionChangesKeepTheFocusedDestinationAndItsRowsAttached() {
        for (scale in listOf(1f, 2f)) {
            val controller = Robolectric.buildActivity(Activity::class.java).create()
            val activity = controller.get()
            val manager = activity.getSystemService(AccessibilityManager::class.java)
            val wasEnabled = manager.isEnabled
            val wasExploring = manager.isTouchExplorationEnabled
            shadowOf(manager).setEnabled(true)
            shadowOf(manager).setTouchExplorationEnabled(true)
            try {
                val context = activity.createConfigurationContext(Configuration(activity.resources.configuration)
                    .apply { fontScale = scale })
                val theme = ZfmTheme.resolve(context, dark = true)
                val destination = View(context).apply {
                    contentDescription = "Images"
                    isFocusable = true
                    isFocusableInTouchMode = true
                    isClickable = true
                }
                val body = FrameLayout(context).apply {
                    addView(destination, FrameLayout.LayoutParams(120, 64))
                }
                val maintenance = ZfmHomeSection.action(context, theme, "Pin a folder") {}
                val section = ZfmHomeSection(context, theme, "Folders", body, maintenance)
                val root = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    configureNativeFocusParking()
                    addView(section, LinearLayout.LayoutParams(-1, -2))
                }
                activity.setContentView(root)
                controller.start().resume().visible().windowFocusChanged(true)
                fun frame() {
                    val decor = activity.window.decorView
                    decor.measure(View.MeasureSpec.makeMeasureSpec(393, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(873, View.MeasureSpec.EXACTLY))
                    decor.layout(0, 0, 393, 873)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                }
                frame()
                assertTrue("The destination must be visible before requesting focus, scale=$scale",
                    destination.getGlobalVisibleRect(android.graphics.Rect()))
                assertTrue(body.height >= destination.height && destination.height > 0)
                assertTrue(destination.requestFocusFromTouch())
                assertTrue(destination.performAccessibilityAction(
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null))
                assertTrue(destination.hasFocus())
                assertTrue(destination.isAccessibilityFocused)
                frame()
                assertTrue("Focus must survive an unchanged frame, scale=$scale", destination.hasFocus())
                assertTrue(destination.isAccessibilityFocused)
                val rows = listOf(section.heading, body, maintenance)
                val parameters = rows.map { it.layoutParams }
                var attachmentChanges = 0
                rows.forEach { row -> row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) { attachmentChanges++ }
                    override fun onViewDetachedFromWindow(view: View) { attachmentChanges++ }
                }) }
                val group = section.getChildAt(0) as NativeGroupLayout
                for (bottomUp in listOf(true, false, true)) {
                    section.bindDirection(bottomUp)
                    assertTrue("Focus immediately after reordering, scale=$scale bottomUp=$bottomUp",
                        destination.hasFocus())
                    frame()
                    val expected = if (bottomUp) listOf(maintenance, body, section.heading) else rows
                    assertEquals(expected, (0 until group.pointerContent.childCount)
                        .map(group.pointerContent::getChildAt))
                    assertEquals("Changing direction must not detach the current control", 0, attachmentChanges)
                    assertTrue("The destination must remain visible, scale=$scale bottomUp=$bottomUp",
                        destination.getGlobalVisibleRect(android.graphics.Rect()))
                    assertTrue(body.height >= destination.height && destination.height > 0)
                    assertTrue("Keyboard focus after layout, scale=$scale bottomUp=$bottomUp",
                        destination.hasFocus())
                    assertTrue("Accessibility focus after layout, scale=$scale bottomUp=$bottomUp",
                        destination.isAccessibilityFocused)
                    rows.forEachIndexed { index, row ->
                        assertTrue(row.isAttachedToWindow)
                        assertSame(parameters[index], row.layoutParams)
                    }
                }
            } finally {
                controller.close()
                shadowOf(manager).setTouchExplorationEnabled(wasExploring)
                shadowOf(manager).setEnabled(wasEnabled)
            }
        }
    }
}
