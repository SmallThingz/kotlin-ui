package smallthingz.ui.components

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.text.TextStyle
import smallthingz.ui.text.font.createFontFamilyResolver
import smallthingz.ui.unit.Density

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NativeButtonOutlineCoherenceTest {
    // Observe density reads inside the actual owned provider without replacing its identity.
    private class QueryDensity : Density {
        override val fontScale = 1f
        var value = 1f
        var providerClass = ""
        val queries = mutableListOf<Float>()
        var onNextQuery: (() -> Unit)? = null

        override val density: Float get() {
            if (Thread.currentThread().stackTrace.any {
                    it.className == providerClass && it.methodName == "getOutline"
                }) {
                queries += value
                val callback = onNextQuery
                onNextQuery = null
                callback?.invoke()
            }
            return value
        }
    }

    private class Fixture(activity: Activity) {
        val root = FrameLayout(activity)
        val density = QueryDensity()
        val button = NativeMaterialButtonView(activity, false, TextStyle.Default, density,
            createFontFamilyResolver(activity), NativeMaterialButtonStyle(horizontalPaddingDp = 12, radiusDp = 8f)) {}
        val content: View = button.getChildAt(0)

        init {
            density.providerClass = checkNotNull(button.outlineProvider).javaClass.name
            activity.setContentView(root)
            root.addView(button, FrameLayout.LayoutParams(320, 96))
            layout()
            layout()
            assertTrue(density.queries.isEmpty())
        }

        fun layout() {
            density.queries.clear()
            button.forceLayout()
            button.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY))
            button.layout(0, 0, 320, 96)
        }
    }

    private fun withButton(test: Fixture.() -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup().visible()
        try {
            Fixture(controller.get()).test()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun nestedExternalInvalidationRefreshesBothOwnersOnNextLayout() = withButton {
        density.value = 2f
        density.onNextQuery = { content.invalidateOutline() }
        button.invalidateOutline()
        assertEquals(listOf(2f, 2f), density.queries)
        density.value = 1f
        layout()
        assertEquals(listOf(1f, 1f), density.queries)
        layout()
        assertTrue(density.queries.isEmpty())
    }

    @Test fun failedExternalCallbackRetriesOnlyItsOwner() = withButton {
        for (target in listOf(button, content)) {
            val failure = IllegalStateException("outline read failed")
            density.onNextQuery = { throw failure }
            assertSame(failure, assertThrows(IllegalStateException::class.java) { target.invalidateOutline() })
            layout()
            assertEquals(listOf(1f), density.queries)
            layout()
            assertTrue(density.queries.isEmpty())
        }
    }

    @Test fun reattachmentRebuildsOutlinesAndInvalidatesThePreviousLayoutKeys() = withButton {
        root.removeView(button)
        assertTrue(!button.isAttachedToWindow)
        density.queries.clear()
        density.value = 2f
        button.invalidateOutline()
        assertTrue(density.queries.isEmpty())
        root.addView(button)
        assertTrue("Reattachment must query intermediate geometry", 2f in density.queries)
        density.value = 1f
        layout()
        assertEquals(listOf(1f, 1f), density.queries)
        layout()
        assertTrue(density.queries.isEmpty())
    }
}
