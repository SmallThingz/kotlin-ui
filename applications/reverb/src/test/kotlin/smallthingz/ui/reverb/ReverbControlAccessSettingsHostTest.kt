package smallthingz.ui.reverb

import android.app.Activity
import android.app.Application
import android.os.Parcelable
import android.text.InputType
import android.util.SparseArray
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.components.NativeGroupLayout
import smallthingz.ui.components.NativeThemedToolbarAction
import smallthingz.ui.text.view.ParagraphView

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReverbControlAccessSettingsHostTest {
    @Test fun settingsPageHeadersAndNamedGroupsRetainHostActionsAndExactRowOrder() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        try {
            val env = ReverbEnvironment(activity, false)
            val sections = ReverbControlScreenSections(activity, env)
            val themeSelector = View(activity)
            val pages = listOf("browser", "apps", "sync", "extension").map { key ->
                ReverbControlAccessPage(key, key, if (key == "extension") "browser" else "Settings",
                    android.R.drawable.ic_menu_info_details, key, showInOverview = key != "extension")
            }
            val calls = mutableListOf<String>()
            val presentation = ReverbControlAccessSettings(activity, env.theme, sections,
                themeSelector, pages, android.R.drawable.ic_menu_revert,
                { calls += "back" }, { calls += it })
            assertEquals(pages.map { it.key }, presentation.headers.keys.toList())
            assertEquals(listOf("browser", "apps", "sync"), presentation.links.keys.toList())
            assertEquals(2, presentation.overview.childCount)
            assertSame(themeSelector, presentation.overview.getChildAt(0))
            val overview = presentation.overview.getChildAt(1) as NativeGroupLayout
            assertEquals(presentation.links.values.map { it.view },
                (0 until overview.pointerContent.childCount).map { overview.pointerContent.getChildAt(it) })
            val rows = List(10) { View(activity) }
            val browser = presentation.browser("browser", rows[0], rows[1], rows[2], rows[3],
                rows[4], rows[5], rows[6], rows[7], rows[8], rows[9]) as NativeGroupLayout
            assertEquals(rows, (0 until browser.pointerContent.childCount).map { browser.pointerContent.getChildAt(it) })
            assertEquals("browser", browser.accessibilityPaneTitle)
            val local = View(activity); val permission = View(activity)
            val apps = presentation.apps("apps", local, permission) as NativeGroupLayout
            assertEquals(listOf(local, permission),
                (0 until apps.pointerContent.childCount).map { apps.pointerContent.getChildAt(it) })
            assertEquals("apps", apps.accessibilityPaneTitle)
            val sync = presentation.sync("sync")
            assertEquals(0, sync.childCount)
            assertEquals("sync", sync.accessibilityPaneTitle)
            val root = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(presentation.headers.getValue("extension"))
                addView(presentation.overview)
            }
            activity.setContentView(root)
            controller.windowFocusChanged(true)
            root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 360, 640)
            fun descendants(v: View): List<View> = buildList {
                add(v)
                if (v is ViewGroup) for (i in 0 until v.childCount) addAll(descendants(v.getChildAt(i)))
            }
            val header = presentation.headers.getValue("extension")
            assertTrue(descendants(header).filterIsInstance<ParagraphView>().any {
                it.getText() == "extension" && it.isAccessibilityHeading
            })
            assertTrue(descendants(header).filterIsInstance<NativeThemedToolbarAction>()
                .single().accessibilityAction.performClick())
            assertTrue(presentation.links.getValue("browser").performClick())
            assertEquals(listOf("back", "browser"), calls)
            presentation.links.values.forEach { it.close() }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun bridgeControllerExposesNativeHandlesWithoutSavingOrAutofillingCredentialFields() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        val activity = controller.get()
        try {
            val env = ReverbEnvironment(activity, false)
            val sections = ReverbControlScreenSections(activity, env)
            val calls = mutableListOf<String>()
            val bridge = sections.bridgeController(env.theme, "Origin", "Pairing token", "Remember",
                "Connect", "Forget", { calls += "remember:$it" },
                { calls += "connect" }, { calls += "forget" })
            activity.setContentView(bridge.view)
            controller.windowFocusChanged(true)
            assertEquals(listOf(bridge.fields, bridge.remember, bridge.note, bridge.forget),
                (0 until bridge.content.childCount).map { bridge.content.getChildAt(it) })
            assertEquals(3, bridge.fields.childCount)
            assertSame(bridge.connect, bridge.fields.getChildAt(2))
            assertNotEquals(View.NO_ID, bridge.origin.id)
            assertNotEquals(View.NO_ID, bridge.secret.id)
            assertNotEquals(bridge.origin.id, bridge.secret.id)
            assertEquals(bridge.secret.id, bridge.origin.nextFocusForwardId)
            for (editor in listOf(bridge.origin, bridge.secret)) {
                assertFalse(editor.isSaveEnabled)
                assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO, editor.importantForAutofill)
                assertEquals(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
                    editor.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
            }
            assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI, bridge.origin.inputType)
            assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, bridge.secret.inputType)
            assertEquals(EditorInfo.IME_ACTION_NEXT, bridge.origin.imeOptions and EditorInfo.IME_MASK_ACTION)
            assertEquals(EditorInfo.IME_ACTION_DONE, bridge.secret.imeOptions and EditorInfo.IME_MASK_ACTION)
            assertTrue(bridge.connect.filterTouchesWhenObscured)
            assertTrue(bridge.forget.filterTouchesWhenObscured)
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, bridge.note.accessibilityLiveRegion)
            bridge.origin.setText("https://example.invalid")
            bridge.secret.setText("synthetic-fixture")
            val state = SparseArray<Parcelable>()
            bridge.view.saveHierarchyState(state)
            assertNull(state[bridge.origin.id]); assertNull(state[bridge.secret.id])
            assertTrue(calls.isEmpty())
            bridge.connect.close(); bridge.forget.close(); bridge.remember.close()
        } finally { controller.pause().stop().destroy() }
    }
}
