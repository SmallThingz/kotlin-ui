package smallthingz.ui.components

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import smallthingz.ui.common.ControlTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativePermissionDialogTest {
    class LargeTypeActivity : Activity() {
        override fun attachBaseContext(base: Context) {
            super.attachBaseContext(base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                fontScale = 1.8f
            }))
        }
    }

    private val palette = NativeColorScheme.fallback(false)
    private var allows = 0
    private var denies = 0
    private var cancels = 0
    private lateinit var dialog: Dialog
    private lateinit var api: NativePermissionDialog
    private val panel get() = dialog.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup

    private fun open(activity: Activity = Robolectric.buildActivity(Activity::class.java).setup().get(),
                     summary: String = "Share the selected items?", scope: View? = null,
                     denyLabel: String = "Deny", allowLabel: String = "Allow") {
        api = NativePermissionDialog(activity, palette, ColorDrawable(Color.BLUE), "Reader", summary,
            denyLabel, allowLabel, scope, { denies++ }, { allows++ }, { cancels++ })
        api.show()
        dialog = ShadowDialog.getLatestDialog()
        shadowOf(Looper.getMainLooper()).idle()
        // Explicit modeled window focus for host tests, not physical-window/IME evidence.
        val decor = dialog.window!!.decorView
        val attachInfo = ReflectionHelpers.getField<Any>(decor, "mAttachInfo")
        ReflectionHelpers.setField(attachInfo, "mHasWindowFocus", true)
        dialog.onWindowFocusChanged(true)
        measure(328, 600)
        check(decor.hasWindowFocus())
    }

    private fun nodes(view: View): List<View> = buildList {
        add(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) addAll(nodes(view.getChildAt(i)))
    }
    private fun buttons(): List<NativeMaterialButtonView> {
        val actions = nodes(panel).filterIsInstance<NativeMaterialButtonView>()
        return listOf(actions.last(), actions.first()) // public decision order: Deny, Allow
    }
    private fun label(value: String) = nodes(panel).filterIsInstance<TextView>().single { it.text.toString() == value }

    private fun measure(width: Int, maxHeight: Int) {
        panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        panel.layout(0, 0, width, panel.measuredHeight)
    }

    private fun openAppAccess(activity: Activity, requesterPackage: String = "app.reader",
        recipientPackage: String = "app.library", allowLabel: String = "Allow", denyLabel: String = "Deny") {
        api = createNativeAppAccessPermissionDialog(activity, ControlTheme.resolve(activity, false),
            NativePermissionAppIdentity(ColorDrawable(Color.BLUE), "Reader", requesterPackage),
            NativePermissionAppIdentity(ColorDrawable(Color.GREEN), "Library", recipientPackage),
            "Allow Reader full access to Library?", denyLabel, allowLabel,
            { denies++ }, { allows++ }, { cancels++ })
        api.showAtBottom()
        dialog = ShadowDialog.getLatestDialog()
        shadowOf(Looper.getMainLooper()).idle()
        val decor = dialog.window!!.decorView
        val attachInfo = ReflectionHelpers.getField<Any>(decor, "mAttachInfo")
        ReflectionHelpers.setField(attachInfo, "mHasWindowFocus", true)
        dialog.onWindowFocusChanged(true)
    }

    private fun assertFullWidthStack() {
        val (deny, allow) = buttons()
        assertEquals(allow.parent, deny.parent)
        val group = allow.parent as ViewGroup
        assertEquals(group.width, allow.width)
        assertEquals(group.width, deny.width)
        assertEquals(0, allow.left)
        assertEquals(0, deny.left)
        assertTrue(allow.bottom <= deny.top)
        assertTrue(allow.height >= 48 && deny.height >= 48)
        val footer = nodes(panel).filterIsInstance<ScrollView>().last()
        assertEquals(footer.width, group.width)
        assertTrue(footer.bottom <= panel.height)
    }

    /** Optional native-graphics host evidence; never emitted into source or claimed as device UI. */
    private fun render(name: String) {
        val directory = System.getProperty("nativePermissionDialog.renderDir") ?: return
        val folder = File(directory)
        check(folder.isDirectory || folder.mkdirs())
        val bitmap = Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)
        try {
            panel.draw(Canvas(bitmap))
            File(folder, "$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally { bitmap.recycle() }
    }

    private fun assertArrowCenteredOnIcons() {
        val arrow = nodes(panel).filterIsInstance<TextView>().single {
            it.text.toString() in listOf("\u2192", "\u2190")
        }
        val identityRow = arrow.parent as ViewGroup
        val icons = nodes(identityRow).filterIsInstance<ImageView>()
        assertEquals(2, icons.size)
        val arrowCenter = (arrow.top + arrow.bottom) / 2f
        for (icon in icons) {
            val bounds = Rect(0, 0, icon.width, icon.height)
            identityRow.offsetDescendantRectToMyCoords(icon, bounds)
            assertEquals("arrow must align with the icon, not its wrapping package column",
                bounds.exactCenterY(), arrowCenter, 0.5f)
        }
    }

    @Test @Config(qualifiers = "w900dp-h900dp-mdpi")
    fun appAccessUsesWideHostAndOneQuestionWithFullWidthStackedActions() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        openAppAccess(activity)
        assertTrue("new recipe must not retain the legacy360dp cap", dialog.window!!.attributes.width > 360)
        measure(dialog.window!!.attributes.width, 850)
        assertFullWidthStack()
        val visibleText = nodes(panel).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }
            .map { it.text.toString() }
        assertEquals(listOf("app.reader", "\u2192", "app.library", "Allow Reader full access to Library?"), visibleText)
        val question = label("Allow Reader full access to Library?")
        val from = label("app.reader").parent as View
        val to = label("app.library").parent as View
        assertTrue(question.isAccessibilityHeading)
        assertEquals(from.id, question.accessibilityTraversalBefore)
        assertEquals(from.id, to.accessibilityTraversalAfter)
        assertEquals("Reader, app.reader", from.contentDescription)
        assertEquals("Library, app.library", to.contentDescription)
        assertTrue(from.left < to.left)
        assertEquals(2, nodes(panel).filterIsInstance<ImageView>().size)
        assertTrue(nodes(panel).filterIsInstance<ImageView>().all {
            it.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO
        })
        render("app-access-wide")
        api.dismiss()
    }

    @Test fun appAccessPhoneRenderKeepsBothActionsAcrossTheContentWidth() {
        openAppAccess(Robolectric.buildActivity(Activity::class.java).setup().get())
        measure(312, 580)
        assertFullWidthStack()
        assertTrue(panel.height <= 580)
        render("app-access-phone")
        try { assertArrowCenteredOnIcons() } finally { api.dismiss() }
    }

    @Test fun appAccessCompactLargeRtlWrapsPackagesAndKeepsIndependentActionViewport() {
        val requester = "org.example.requester.with.a.very.long.package.identifier"
        val recipient = "org.example.recipient.with.another.long.package.identifier"
        val activity = Robolectric.buildActivity(LargeTypeActivity::class.java).setup().get()
        val info = activity.applicationInfo
        val previousFlags = info.flags
        // The shared library has no application RTL declaration; model the consuming app's host.
        info.flags = previousFlags or ApplicationInfo.FLAG_SUPPORTS_RTL
        try {
            openAppAccess(activity,
                requester, recipient, "Allow this application", "Deny this request")
            panel.layoutDirection = View.LAYOUT_DIRECTION_RTL
            measure(232, 310)
            assertEquals(View.LAYOUT_DIRECTION_RTL, panel.layoutDirection)
            assertFullWidthStack()
            val from = label(requester)
            val to = label(recipient)
            for (label in listOf(from, to)) {
                assertEquals(View.TEXT_DIRECTION_LTR, label.textDirection)
                assertTrue(label.lineCount > 1)
                assertEquals(label.text.length, label.layout.getLineEnd(label.lineCount - 1))
                assertEquals(0, label.layout.getEllipsisCount(label.lineCount - 1))
                assertTrue(label.height >= label.layout.height)
            }
            assertTrue((from.parent as View).left > (to.parent as View).left)
            assertEquals("\u2190", label("\u2190").text.toString())
            val scrolls = nodes(panel).filterIsInstance<ScrollView>()
            assertTrue(scrolls.first().bottom <= scrolls.last().top)
            assertTrue(scrolls.first().canScrollVertically(1))
            assertTrue(panel.height <= 310)
            for (button in buttons()) {
                val paragraph = checkNotNull(button.label.currentParagraph)
                assertFalse(paragraph.didExceedMaxLines)
                assertTrue(button.label.height + 1f >= paragraph.height)
            }
            render("app-access-compact-large-rtl")
            assertArrowCenteredOnIcons()
        } finally {
            api.dismiss()
            info.flags = previousFlags
        }
    }

    @Test fun appAccessRetainsFocusBusyTerminalErrorAndSilentRetirementGuards() {
        openAppAccess(Robolectric.buildActivity(Activity::class.java).setup().get())
        measure(312, 580)
        val (deny, allow) = buttons()
        dialog.onWindowFocusChanged(false)
        assertFalse(allow.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        allow.performClick()
        deny.performClick()
        dialog.cancel()
        assertEquals(listOf(0, 0, 0), listOf(allows, denies, cancels))
        dialog.onWindowFocusChanged(true)
        allow.performClick()
        allow.performClick()
        deny.performClick()
        dialog.cancel()
        assertEquals(listOf(1, 0, 0), listOf(allows, denies, cancels))
        api.setAllowEnabled(false)
        api.setError("Request expired")
        api.setBusy(false)
        measure(312, 580)
        assertFalse(allow.isEnabled)
        assertTrue(deny.isEnabled)
        assertEquals(1, nodes(panel).filterIsInstance<TextView>().count {
            it.visibility == View.VISIBLE && it.text.toString() == "Request expired"
        })
        allow.performClick()
        assertEquals(1, allows)
        api.dismiss()
        dialog.cancel()
        deny.performClick()
        assertEquals(listOf(1, 0, 0), listOf(allows, denies, cancels))
    }

    @Test fun shortPromptWrapsAndUsesAnAccessibleCenteredWindow() {
        open()
        val window = dialog.window!!
        assertEquals(Gravity.CENTER, window.attributes.gravity)
        assertTrue(window.attributes.width in 1..400)
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
        measure(328, 600)
        assertTrue("short height ${panel.height}", panel.height in 1..600)
        assertFalse(nodes(panel).filterIsInstance<ScrollView>().first().canScrollVertically(1))
        assertTrue(label("Reader").isAccessibilityHeading)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, nodes(panel).filterIsInstance<ImageView>().single().importantForAccessibility)
        assertEquals(listOf("Deny", "Allow"), buttons().map { it.label.getText() })
        assertTrue(buttons().all { it.height >= 48 && it.width >= 48 && it.isFocusable })
    }

    @Test fun largeTypeAndLongTextScrollIndependentlyOfBothActions() {
        val activity = Robolectric.buildActivity(LargeTypeActivity::class.java).setup().get()
        val editor = EditText(activity)
        open(activity, "A long description of the requested permissions. ".repeat(40), editor,
            "Reject this request", "Allow selected items")
        for (availableHeight in listOf(900, 310)) {
            measure(280, availableHeight)
            assertTrue(panel.height <= availableHeight)
            val scroll = nodes(panel).filterIsInstance<ScrollView>().first()
            assertTrue(scroll.canScrollVertically(1))
            val footer = nodes(panel).filterIsInstance<ScrollView>().last()
            assertTrue(scroll.bottom <= footer.top && footer.bottom <= panel.height)
            for (button in buttons()) {
                assertTrue(button.height >= 48 && button.width >= 48)
                val paragraph = checkNotNull(button.label.currentParagraph)
                assertFalse(paragraph.didExceedMaxLines)
                assertTrue(button.label.height + 1f >= paragraph.height)
            }
            val oldTop = footer.top
            scroll.scrollTo(0, scroll.getChildAt(0).height)
            assertTrue(scroll.scrollY > 0)
            assertEquals(oldTop, footer.top)
            scroll.scrollTo(0, 0)
        }
        assertTrue(nodes(panel).contains(editor))
    }

    @Test fun failureKeepsStateAndBusySuppressesActionsAndBack() {
        open()
        val (deny, allow) = buttons()
        allow.performClick()
        api.setError("Request expired")
        assertEquals(View.VISIBLE, label("Request expired").visibility)
        assertEquals(1, allows)
        assertTrue(dialog.isShowing)
        api.setBusy(true)
        assertFalse(allow.isEnabled || deny.isEnabled)
        allow.performClick()
        deny.performClick()
        @Suppress("DEPRECATION")
        dialog.onBackPressed()
        assertTrue(dialog.isShowing)
        assertEquals(1, allows)
        assertEquals(0, denies)
        api.setBusy(false)
        val error = label("Request expired")
        api.setError(null)
        assertEquals(View.GONE, error.visibility)
        deny.performClick()
        assertEquals(1, denies)
        assertTrue(dialog.isShowing)
        api.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, cancels)
    }

    @Test fun keyboardAndAccessibilityCanActivateDecisions() {
        open()
        val (deny, allow) = buttons()
        assertTrue(deny.requestFocusFromTouch())
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            dialog.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_DPAD_CENTER))
        }
        api.setBusy(false)
        assertTrue(allow.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(1, denies)
        assertEquals(1, allows)
        assertTrue(dialog.isShowing)
    }

    @Test fun terminalErrorKeepsAllowDisabledAcrossBusyTransitionsAndLeavesCancelAvailable() {
        open()
        val (deny, allow) = buttons()
        api.setAllowEnabled(false)
        api.setBusy(true)
        api.setAllowEnabled(true)
        assertFalse(allow.isEnabled)
        api.setAllowEnabled(false)
        api.setError("Request expired")
        api.setBusy(false)
        assertFalse(allow.isEnabled)
        assertTrue(deny.isEnabled)
        allow.performClick()
        assertEquals(0, allows)
        deny.performClick()
        assertEquals(1, denies)
        api.setBusy(false)
        api.setAllowEnabled(true)
        assertTrue(allow.isEnabled)
        api.setAllowEnabled(false)
        @Suppress("DEPRECATION")
        dialog.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertEquals(1, cancels)
    }

    @Test fun backAndEscapeCancelOnceWhileOutsideTapIsIgnored() {
        for (input in listOf("back", "outside", "escape")) {
            open()
            when (input) {
                "back" -> @Suppress("DEPRECATION") dialog.onBackPressed()
                "outside" -> MotionEvent.obtain(0, 0, MotionEvent.ACTION_OUTSIDE, -100f, -100f, 0).also {
                    dialog.dispatchTouchEvent(it)
                    it.recycle()
                }
                "escape" -> for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    dialog.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_ESCAPE))
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            if (input == "outside") {
                assertTrue(dialog.isShowing)
                api.dismiss()
            } else assertFalse(input, dialog.isShowing)
        }
        assertEquals(2, cancels)
        assertEquals(0, allows + denies)
    }

    @Test fun obscuredMiddleOfGestureBlocksAllowUntilFreshCleanTap() {
        open()
        measure(328, 600)
        val allow = buttons().last()
        fun touch(action: Int, flags: Int = 0) {
            val properties = MotionEvent.PointerProperties().apply { id = 0 }
            val location = IntArray(2)
            allow.getLocationInWindow(location)
            val coords = MotionEvent.PointerCoords().apply {
                x = location[0] + allow.width / 2f
                y = location[1] + allow.height / 2f
            }
            val event = MotionEvent.obtain(1, 2, action, 1, arrayOf(properties), arrayOf(coords),
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, flags)
            dialog.dispatchTouchEvent(event)
            event.recycle()
        }
        for (flag in listOf(MotionEvent.FLAG_WINDOW_IS_OBSCURED, MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)) {
            touch(MotionEvent.ACTION_DOWN)
            touch(MotionEvent.ACTION_MOVE, flag)
            touch(MotionEvent.ACTION_UP)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, allows)
        }
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_UP)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, allows)
    }
}
