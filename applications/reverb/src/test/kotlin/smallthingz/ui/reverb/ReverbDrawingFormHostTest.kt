package smallthingz.ui.reverb

import android.app.Activity
import android.app.Application
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import smallthingz.ui.reverb.ReverbDrawingFormSpec.Field
import smallthingz.ui.reverb.ReverbDrawingFormSpec.Input
import smallthingz.ui.reverb.ReverbDrawingFormSpec.Range

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReverbDrawingFormHostTest {
    @Test fun publicModelCopiesHostContainersAndRejectsInvalidStructure() {
        val groups = linkedMapOf("section" to "Section")
        val options = linkedMapOf("a" to "A", "b" to "B")
        val choice = Field.Choice("a", options)
        val inputs = mutableListOf(Input("choice", "Choice", "section", choice))
        val model = ReverbDrawingFormSpec(groups, inputs, emptyList(), "Apply")
        groups.clear()
        options.clear()
        inputs.clear()
        assertEquals(mapOf("section" to "Section"), model.groups)
        assertEquals(listOf("choice"), model.inputs.map { it.id })
        assertEquals(mapOf("a" to "A", "b" to "B"), choice.options)
        assertThrows(UnsupportedOperationException::class.java) {
            (model.groups as MutableMap<String, String>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (model.inputs as MutableList<Input>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (choice.options as MutableMap<String, String>).clear()
        }
        fun rejects(vararg fields: Input) {
            assertThrows(IllegalArgumentException::class.java) {
                ReverbDrawingFormSpec(emptyMap(), fields.toList(), emptyList(), "Apply")
            }
        }
        rejects(Input("same", "A", null, Field.Toggle(false)), Input("same", "B", null, Field.Text("")))
        rejects(Input("bad", "Bad", "missing", Field.Text("")))
        rejects(Input("bad", "Bad", null, Field.Numeric("NaN", null, null)))
        val tooLongNumber = "0".repeat(ReverbDrawingFormSpec.MAX_TEXT) + "1"
        assertFalse(Field.Numeric("1", null, null).accepts(tooLongNumber))
        rejects(Input("bad", "Bad", null, Field.Numeric(tooLongNumber, null, null)))
        rejects(Input("bad", "Bad", null, Field.Choice("missing", mapOf("a" to "A"))))
        rejects(Input("bad", "Bad", null, Field.Slider(5, 0, 10, 2)))
        val low = Input("low", "Low", null, Field.Slider(2, 0, 10, 2))
        val high = Input("high", "High", null, Field.Slider(6, 0, 10, 2))
        assertThrows(IllegalArgumentException::class.java) {
            ReverbDrawingFormSpec(emptyMap(), listOf(low, high), listOf(Range("Window", low, high, 6, "%")), "Apply")
        }
    }

    @Test fun nativeFormRestoresAtomicallyAndOnlyHostCanReadValidatedSubmission() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val low = Input("low", "Low", null, Field.Slider(2, 0, 10, 2))
        val high = Input("high", "High", null, Field.Slider(6, 0, 10, 2))
        val model = ReverbDrawingFormSpec(mapOf("details" to "Details"), listOf(
            Input("name", "Name", "details", Field.Text("Ada")),
            Input("ratio", "Ratio", null, Field.Numeric("1.5", 0.0, 2.0)),
            Input("choice", "Choice", null, Field.Choice("a", linkedMapOf("a" to "A", "b" to "B"))),
            Input("toggle", "Toggle", null, Field.Toggle(false)), low, high
        ), listOf(Range("Window", low, high, 2, "%")), "Apply")
        val theme = ReverbDesign.theme(activity, false)
        var requests = 0
        val form = ReverbDrawingForm(activity, { theme }, model, "Invalid") { requests++ }
        fun values(draft: Bundle) = draft.keySet().associateWith { draft.getString(it) }
        try {
            activity.setContentView(form.view)
            val original = form.snapshotDraft()
            assertEquals(mapOf("name" to "Ada", "ratio" to "1.5", "choice" to "a",
                "toggle" to "false", "low" to "2", "high" to "6"), form.submissionValues())
            for (bad in listOf(
                Bundle(original).apply { putString("text/name", "Uncommitted"); putString("slider/high", "1") },
                Bundle(original).apply { putString("choice/choice", "unknown") },
                Bundle(original).apply { remove("toggle/toggle"); putString("toggle/other", "true") },
            )) {
                assertFalse(form.restoreDraft(bad))
                assertEquals(values(original), values(form.snapshotDraft()))
            }
            val incomplete = Bundle(original).apply { putString("text/name", "Lin"); putString("number/ratio", "-") }
            assertTrue(form.restoreDraft(incomplete))
            assertEquals(values(incomplete), values(form.snapshotDraft()))
            assertNull(form.submissionValues())
            val complete = Bundle(incomplete).apply {
                putString("number/ratio", "2")
                putString("choice/choice", "b")
                putString("toggle/toggle", "true")
                putString("slider/low", "4")
                putString("slider/high", "10")
            }
            assertTrue(form.restoreDraft(complete))
            assertEquals(mapOf("name" to "Lin", "ratio" to "2", "choice" to "b",
                "toggle" to "true", "low" to "4", "high" to "10"), form.submissionValues())
            form.bindSubmissionEnabled(true)
            form.showResult("Local preview")
            form.hideResult()
            assertEquals("No draft/read/status operation submits", 0, requests)
        } finally {
            form.close()
            assertNull(form.submissionValues())
            assertFalse(form.restoreDraft(Bundle()))
            assertTrue(form.snapshotDraft().isEmpty)
            controller.pause().stop().destroy()
        }
    }
}
