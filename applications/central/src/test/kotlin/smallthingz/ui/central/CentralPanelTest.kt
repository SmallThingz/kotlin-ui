package smallthingz.ui.central

import android.app.Activity
import android.view.ViewGroup
import android.widget.Button
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import smallthingz.ui.common.ControlTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en")
class CentralPanelTest {
    private class FakeHost(activity: Activity) {
        val actions = mutableListOf<CentralAction>()
        val panel = CentralPanel(activity, ControlTheme.resolve(activity, false)) { actions.add(it) }
        val body = panel.view.getChildAt(0) as ViewGroup
        val state = CentralState(
            listOf(LinkedDevice("a", "Test tablet", "Offline")),
            listOf(SyncApp("mail", "BetterMail", "Paused", false),
                SyncApp("other", "Example", "Waiting", true, canChange = false)),
        )
        fun buttons() = (0 until body.childCount).mapNotNull { body.getChildAt(it) as? Button }
        fun button(label: String) = buttons().single { it.text.toString() == label }
    }

    private fun exercise(test: FakeHost.() -> Unit) {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val host = FakeHost(controller.get())
        try {
            controller.get().setContentView(host.panel.view)
            host.panel.bind(host.state)
            host.test()
        } finally {
            host.panel.close()
            controller.pause().stop().destroy()
        }
    }

    @Test fun statusAndReorderKeepFocusedControls() = exercise {
        val focused = button("Unlink Test tablet")
        val mail = body.getChildAt(body.childCount - 2)
        focused.isFocusableInTouchMode = true
        assertTrue(focused.requestFocus())
        panel.bind(state.copy(notice = "Connected", apps = state.apps.reversed()))
        assertSame(focused, button("Unlink Test tablet"))
        assertTrue(focused.hasFocus())
        assertSame(mail, body.getChildAt(body.childCount - 1))
        mail.performClick()
        assertEquals(listOf(CentralAction.SetSync("mail", true)), actions)
    }

    @Test fun pairingIsAttemptScoped() = exercise {
        button("Link another device").performClick()
        val review = Review.Pair("first", "Demo", "123 456")
        panel.bind(state.copy(review = review))
        val stale = button("Codes match")
        val next = review.copy(attemptId = "second")
        panel.bind(state.copy(review = next))
        stale.performClick()
        button("Codes match").performClick()
        panel.bind(state.copy(review = next, busy = true))
        assertTrue(buttons().none { it.isEnabled })
        panel.bind(state.copy(review = review))
        button("Cancel").performClick()
        assertEquals(listOf(CentralAction.StartPairing, CentralAction.ConfirmPairing("second"),
            CentralAction.Cancel(review)), actions)
    }

    @Test fun revokeRequiresPresentDeviceAndConfirmation() = exercise {
        button("Unlink Test tablet").performClick()
        val pending = state.copy(review = Review.Unlink("a"))
        panel.bind(pending)
        val stale = button("Confirm unlink")
        panel.bind(pending.copy(devices = emptyList()))
        assertFalse(buttons().any { it.text.toString() == "Confirm unlink" })
        stale.performClick()
        panel.bind(pending)
        button("Confirm unlink").performClick()
        assertEquals(listOf(CentralAction.RequestUnlink("a"), CentralAction.Revoke("a")), actions)
    }

    @Test fun appControlsRespectHostPolicyAndClosure() = exercise {
        body.getChildAt(body.childCount - 2).performClick()
        body.getChildAt(body.childCount - 1).performClick()
        panel.bind(state.copy(devices = emptyList()))
        body.getChildAt(body.childCount - 2).performClick()
        val retired = button("Link another device")
        panel.close()
        retired.performClick()
        assertEquals(listOf(CentralAction.SetSync("mail", true)), actions)
    }
}
