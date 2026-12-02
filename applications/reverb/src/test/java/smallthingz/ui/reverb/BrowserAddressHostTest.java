package smallthingz.ui.reverb;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.text.Editable;
import android.text.InputType;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import androidx.core.view.ViewCompat;
import kotlin.Unit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import smallthingz.ui.components.NativeTextField;

/** Real Android Views/InputConnection with native Skia; no phone, WebView, app service or network. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BrowserAddressHostTest {
    @Test public void nativeCompositionSelectionAndGoRetainPlainEditorWithUriKeyboardMetadata() throws Exception {
        try (Mounted m = new Mounted()) {
            NativeTextField editor = m.chrome.getAddressEditor();
            int type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            editor.setInputType(type); editor.setSingleLine(true); editor.setSelectAllOnFocus(true);
            editor.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            editor.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            int[] submits = {0};
            editor.setOnEditorActionListener((v, action, event) -> { if (action == EditorInfo.IME_ACTION_GO) { submits[0]++; return true; } return false; });
            assertTrue(editor.requestFocus());
            EditorInfo info = new EditorInfo(); InputConnection connection = editor.onCreateInputConnection(info); assertNotNull(connection);
            try {
                assertEquals(type, editor.getInputType());
                assertEquals("URI variation must exist only in keyboard metadata", type | InputType.TYPE_TEXT_VARIATION_URI, info.inputType);
                assertEquals(EditorInfo.IME_ACTION_GO, info.imeOptions & EditorInfo.IME_MASK_ACTION);
                assertTrue((info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
                assertTrue(connection.setComposingText("alpha beta", 1)); assertTrue(connection.setSelection(2, 7));
                Editable text = editor.getText();
                int start = BaseInputConnection.getComposingSpanStart(text), end = BaseInputConnection.getComposingSpanEnd(text); assertTrue(start >= 0);
                m.chrome.bindTheme(ReverbDesign.INSTANCE.theme(editor.getContext(), true));
                assertSame(text, editor.getText()); assertEquals("alpha beta", text.toString());
                assertEquals(2, editor.getSelectionStart()); assertEquals(7, editor.getSelectionEnd());
                assertEquals(start, BaseInputConnection.getComposingSpanStart(text)); assertEquals(end, BaseInputConnection.getComposingSpanEnd(text));
                assertEquals(View.TEXT_DIRECTION_FIRST_STRONG, editor.getTextDirection());
                assertEquals(0, submits[0]); assertTrue(connection.performEditorAction(EditorInfo.IME_ACTION_GO)); assertEquals(1, submits[0]);
                assertTrue(connection.finishComposingText()); assertEquals(-1, BaseInputConnection.getComposingSpanStart(text));
            } finally { connection.closeConnection(); }
        }
    }

    @Test public void integerApiKeepsCountThroughLegacyBindingAndThemeRebind() throws Exception {
        Context context = context(1f);
        ReverbBrowserChrome chrome = chrome(context, false), reference = chrome(context, true);
        try {
            layout(chrome, 320, 400); layout(reference, 320, 400);
            count(chrome, 1, "1 tab"); Bitmap one = raster(chrome.getTabsAction());
            count(chrome, 2, "2 tabs"); Bitmap two = raster(chrome.getTabsAction());
            try {
                assertFalse("numeric binding must change glyph pixels", one.sameAs(two));
                chrome.bindTabCount("two open tabs"); Bitmap legacy = raster(chrome.getTabsAction());
                try { assertTrue(two.sameAs(legacy)); } finally { legacy.recycle(); }
            } finally { one.recycle(); two.recycle(); }
            chrome.bindTheme(ReverbDesign.INSTANCE.theme(context, true)); count(reference, 2, "2 tabs");
            Bitmap rebound = raster(chrome.getTabsAction()), expected = raster(reference.getTabsAction());
            try { assertTrue("theme rebind retains numeric count", rebound.sameAs(expected)); }
            finally { rebound.recycle(); expected.recycle(); }
            assertEquals("two open tabs", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
            chrome.close(); count(chrome, 99, "99 tabs");
            assertEquals("two open tabs", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
        } finally { chrome.close(); reference.close(); }
    }

    @Test public void retainedCountBoundariesAndContentLifecycle() throws Exception {
        Context context = context(1f);
        ReverbBrowserChrome chrome = chrome(context, false);
        try {
            layout(chrome, 320, 400);
            chrome.getAddressEditor().setText("example.com");

            for (int value : new int[] {0, 1, 99, 100, 99}) {
                count(chrome, value, value + " tabs");
                assertEquals(value + " tabs", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
                assertIntegratedGlyph(chrome, value, false, true);

            }
            Bitmap beforeSpeech = raster(chrome.getTabsAction());
            try {
                count(chrome, 99, "99 pestañas abiertas");
                assertEquals("99 pestañas abiertas", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
                chrome.bindTabCount("ninety-nine open tabs");
                assertEquals("ninety-nine open tabs", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
                Bitmap afterSpeech = raster(chrome.getTabsAction());
                try { assertTrue("equal-count and legacy localization never replace glyph", beforeSpeech.sameAs(afterSpeech)); }
                finally { afterSpeech.recycle(); }
            } finally { beforeSpeech.recycle(); }
            ReverbBrowserChromeAction renamed = new ReverbBrowserChromeAction("tabs-renamed", "Tabs renamed",
                new ReverbBrowserChromeIcon.Shared(ReverbIcon.Close), true);
            chrome.getTabsAction().bindContent(renamed);
            // Detached fixtures have no published accessibility node. The description child is
            // the public semantic label owner, rather than the surrounding clickable leaf.
            assertTrue("content binding updates its actual description child",
                hasDescription(chrome.getTabsAction(), "Tabs renamed"));
            assertIntegratedGlyph(chrome, 99, false, true);
            chrome.bindTheme(ReverbDesign.INSTANCE.theme(context, true));
            assertIntegratedGlyph(chrome, 99, true, true);
            chrome.getTabsAction().bindContent(new ReverbBrowserChromeAction("tabs-renamed", "Tabs renamed",
                new ReverbBrowserChromeIcon.Shared(ReverbIcon.Close), false));
            assertFalse(chrome.getTabsAction().getAccessibilityAction().isEnabled());
            assertIntegratedGlyph(chrome, 99, true, false);
            chrome.getTabsAction().bindContent(renamed);
            assertTrue(chrome.getTabsAction().getAccessibilityAction().isEnabled());
            assertIntegratedGlyph(chrome, 99, true, true);
            assertEquals("ninety-nine open tabs", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
            int[] delivered = {0};
            chrome.setOnChromeAction(id -> { delivered[0]++; return Unit.INSTANCE; });
            chrome.close();
            Bitmap closed = raster(chrome.getTabsAction());
            try {
                count(chrome, 0, "closed mutation must be ignored");
                chrome.bindTabCount("legacy closed mutation must be ignored");
                chrome.getTabsAction().bindContent(action("replacement"));
                chrome.bindTheme(ReverbDesign.INSTANCE.theme(context, false));
                Bitmap after = raster(chrome.getTabsAction());
                try { assertTrue("closed bindings cannot change retired glyph pixels", closed.sameAs(after)); }
                finally { after.recycle(); }
                assertEquals("ninety-nine open tabs", ViewCompat.getStateDescription(chrome.getTabsAction().getAccessibilityAction()).toString());
                assertFalse(chrome.getTabsAction().getAccessibilityAction().isEnabled());
                assertNull("close retires host callback", chrome.getOnChromeAction());
                // Android performClick reports listener presence even for a disabled view;
                // rejection means no callback delivery, not a false framework return value.
                chrome.getTabsAction().getAccessibilityAction().performClick();
                assertEquals("retired action cannot deliver to the former host", 0, delivered[0]);
            } finally { closed.recycle(); }
        } finally { chrome.close(); }
    }

    private static void assertIntegratedGlyph(ReverbBrowserChrome actual, int value, boolean dark, boolean enabled) {
        // Independent expected path: install the count drawable directly into a fresh48dp action.
        // This never calls the numeric Chrome API, so stale retained count cannot match by copying itself.
        ReverbBrowserChrome expected = chrome(actual.getContext(), dark);
        try {
            expected.getTabsAction().bindContent(new ReverbBrowserChromeAction("reference", "reference",
                new ReverbBrowserChromeIcon.Shared(ReverbIcon.Browser), enabled));
            layout(expected, 320, 400);
            float density = actual.getResources().getDisplayMetrics().density;
            int tint = expected.getTabsAction().getSampledIconTint();
            expected.getTabsAction().setGlyph(new android.graphics.drawable.DrawableWrapper(new ReverbBrowserTabCountDrawable(value, density, tint)) {
                @Override public void draw(Canvas canvas) {
                    int checkpoint = canvas.save();
                    canvas.translate(6f * density, 0f);
                    super.draw(canvas);
                    canvas.restoreToCount(checkpoint);
                }
            }, tint);
            Bitmap observed = raster(actual.getTabsAction()), oracle = raster(expected.getTabsAction());
            try { assertTrue("real22dp count matches independent direct drawable: " + value + ",dark=" + dark + ",enabled=" + enabled, observed.sameAs(oracle)); }
            finally { observed.recycle(); oracle.recycle(); }
            assertEquals(48, actual.getTabsAction().getAccessibilityAction().getWidth());
            assertEquals(48, actual.getTabsAction().getAccessibilityAction().getHeight());
        } finally { expected.close(); }
    }
    private static boolean hasDescription(View view, String label) {
        if (label.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) if (hasDescription(group.getChildAt(i), label)) return true;
        }
        return false;
    }

    private static void count(ReverbBrowserChrome chrome, int value, String description) throws Exception {
        chrome.bindTabCount(value, description);
    }
    private static Context context(float font) {
        Configuration config = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration()); config.fontScale = font;
        return new ContextThemeWrapper(RuntimeEnvironment.getApplication().createConfigurationContext(config), android.R.style.Theme_Material_Light_NoActionBar);
    }
    private static ReverbBrowserChrome chrome(Context context, boolean dark) {
        return new ReverbBrowserChrome(context, ReverbDesign.INSTANCE.theme(context, dark), "Search or type URL", action("site"), action("tabs"), action("menu"));
    }
    private static ReverbBrowserChromeAction action(String id) { return new ReverbBrowserChromeAction(id, id, new ReverbBrowserChromeIcon.Shared(ReverbIcon.Browser), true); }
    private static void layout(View v, int w, int h) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0,0,w,h); }
    private static Bitmap raster(View v) { Bitmap b = Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888); v.draw(new Canvas(b)); return b; }
    private static class Mounted implements AutoCloseable {
        final ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        final Activity activity = controller.get();
        final ReverbTheme theme = ReverbDesign.INSTANCE.theme(activity, false);
        final ReverbBrowserChrome chrome = chrome(activity, false);
        final View sink = new View(activity);
        Mounted() { sink.setFocusableInTouchMode(true); chrome.attachRenderer(sink); activity.setContentView(chrome); layout(chrome,320,400); assertTrue(sink.requestFocus()); }
        public void close() { chrome.close(); controller.pause().stop().destroy(); }
    }
}
