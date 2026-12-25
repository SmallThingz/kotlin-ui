package smallthingz.ui.reverb

import org.junit.Assert.*
import org.junit.Test

class ReverbBrowserDownloadsTest {
    private fun row(state: ReverbDownloadState, pause: Boolean = false, resume: Boolean = false,
        open: Boolean = false, total: Long? = 10) = ReverbDownloadRow("fixture", 7, "file.bin",
        2, total, state, "status", "bytes", pause, resume, open)

    @Test fun resumeAndPauseAreNeverAdvertisedWithoutExactCapability() {
        assertEquals(listOf(ReverbDownloadAction.CANCEL), row(ReverbDownloadState.ACTIVE).actions())
        assertEquals(listOf(ReverbDownloadAction.PAUSE, ReverbDownloadAction.CANCEL),
            row(ReverbDownloadState.ACTIVE, pause = true).actions())
        assertEquals(listOf(ReverbDownloadAction.RESTART, ReverbDownloadAction.DISCARD),
            row(ReverbDownloadState.PAUSED).actions())
        assertEquals(listOf(ReverbDownloadAction.RESUME, ReverbDownloadAction.DISCARD),
            row(ReverbDownloadState.PAUSED, resume = true).actions())
        assertEquals(listOf(ReverbDownloadAction.RETRY, ReverbDownloadAction.DISCARD),
            row(ReverbDownloadState.INTERRUPTED, resume = true).actions())
        assertEquals(listOf(ReverbDownloadAction.READMIT_LINK, ReverbDownloadAction.DISCARD),
            row(ReverbDownloadState.WAITING_LINK).actions())
        assertEquals(listOf(ReverbDownloadAction.REVIEW), row(ReverbDownloadState.STORAGE_UNCERTAIN).actions())
        assertEquals(listOf(ReverbDownloadAction.REMOVE), row(ReverbDownloadState.COMPLETE).actions())
        assertEquals(listOf(ReverbDownloadAction.OPEN, ReverbDownloadAction.REMOVE),
            row(ReverbDownloadState.COMPLETE, open = true).actions())
        assertNull(row(ReverbDownloadState.ACTIVE, total = null).progress)
        assertEquals(.2f, row(ReverbDownloadState.ACTIVE).progress!!, .00001f)
        assertThrows(IllegalArgumentException::class.java) { row(ReverbDownloadState.QUEUED, pause = true) }
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class, sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class ReverbBrowserDownloadsPanelHostTest {
    @Test fun progressRetainsNativeRowsAndScrollAndCloseRetiresControls() {
        val controller = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity = controller.get()
        val panel = ReverbBrowserPanelDownloads(activity, ReverbDesign.theme(activity, false),
            ReverbDownloadLabels("Downloads", "Back", "No downloads", ReverbDownloadAction.entries.associateWith { it.name }))
        try {
            activity.setContentView(panel)
            controller.windowFocusChanged(true)
            val rows = List(12) { i -> ReverbDownloadRow("job-$i", 1, "fixture-$i.bin", 4, 10,
                ReverbDownloadState.ACTIVE, "Downloading", "4 / 10", pauseEligible = true) }
            panel.bindRows(rows)
            fun layout() {
                panel.measure(android.view.View.MeasureSpec.makeMeasureSpec(360, android.view.View.MeasureSpec.EXACTLY),
                    android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.EXACTLY))
                panel.layout(0,0,360,640)
            }
            fun descendants(view: android.view.View): List<android.view.View> = buildList {
                add(view)
                if (view is android.view.ViewGroup) for (i in 0 until view.childCount)
                    addAll(descendants(view.getChildAt(i)))
            }
            layout()
            val scroll = descendants(panel).filterIsInstance<android.widget.ScrollView>().single()
            val buttons = descendants(panel).filterIsInstance<smallthingz.ui.components.NativeMaterialButtonView>()
            assertEquals(24, buttons.size)
            val progress = descendants(panel).filterIsInstance<smallthingz.ui.components.NativeDeterminateLinearProgress>()
            assertEquals(12, progress.size)
            scroll.scrollTo(0,100)
            assertTrue(scroll.scrollY > 0)
            val oldScroll = scroll.scrollY
            panel.bindRows(rows.map { it.copy(bytes = 5, progressText = "5 / 10") })
            layout()
            assertEquals(oldScroll, scroll.scrollY)
            assertEquals(buttons, descendants(panel).filterIsInstance<smallthingz.ui.components.NativeMaterialButtonView>())
            assertEquals(progress, descendants(panel).filterIsInstance<smallthingz.ui.components.NativeDeterminateLinearProgress>())
            panel.close()
            assertTrue(descendants(panel).filterIsInstance<smallthingz.ui.components.NativeMaterialButtonView>().isEmpty())
        } finally { panel.close(); controller.pause().stop().destroy() }
    }
}
