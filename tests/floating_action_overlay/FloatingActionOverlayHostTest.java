import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.Insets;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import kotlin.Unit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import smallthingz.ui.components.NativeBottomActionDock;
import smallthingz.ui.components.NativeMaterialButtonView;
import smallthingz.ui.reverb.*;

/** Actual shared views with synthetic host-owned rows/previews. Native host rendering/input only;
 * not Control tail-follow, a real web page, device composition, or cross-window passthrough.
 * Run each selected method in a fresh SDK36 JVM with producer/class origins externally bound.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class, qualifiers = "en-rUS-w380dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class FloatingActionOverlayHostTest {
    @Test public void homeStartPreservesViewportPaintAndManualLastRowClearance() throws Exception {
        for (float font : new float[] {1f, 2f}) try (Home h = new Home(font, false)) {
            for (int i = 0; i < 20; i++) {
                TextView row = row(h.context, i, font);
                h.frame.getControlsContent().addView(row, new LinearLayout.LayoutParams(-1, h.rowHeight));
            }
            h.frame.getControlsContent().setBackground(new ProbePaint());
            h.place();
            Rect without = relative(h.root, h.scroll);
            h.frame.showPrimaryAction(true); h.place();
            Rect with = relative(h.root, h.scroll);
            assertViewport(without, with, h.height);
            assertTrue(h.frame.getControlsContent().getPaddingBottom() >= h.dock.getHeight() + h.inset);
            h.scroll.scrollTo(0, h.rowHeight * 5); h.place();
            verifyPaint(h.root, h.dock, "home-start-font" + font);
            int[] downs = {0};
            h.frame.getControlsContent().setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downs[0]++; return true; });
            Rect action = relative(h.root, h.button);
            tap(h.root, action.left - 3f, action.exactCenterY());
            assertEquals("Transparent gutter reaches underlying scroll content", 1, downs[0]);
            assertEquals(0, h.actions);
            tap(h.root, action.exactCenterX(), action.exactCenterY());
            assertEquals("Actual retained Start callback", 1, h.actions);
            h.frame.getControlsContent().setOnTouchListener(null);
            end(h.scroll, h::place);
            View last = h.frame.getControlsContent().getChildAt(19);
            assertClear(h.root, last, h.button, h.scroll);
            save(h.root, "home-start-last-font" + font + ".png");
            h.frame.showPrimaryAction(false); h.place();
            assertEquals("Hidden action restores original viewport", without, relative(h.root, h.scroll));
        }
    }

    @Test public void runningTranscriptManuallyScrollsLastCommandAboveStop() throws Exception {
        for (float font : new float[] {1f, 2f}) try (Home h = new Home(font, true)) {
            h.list.setAdapter(new Rows(h.context, font, h.rowHeight));
            h.place();
            Rect without = relative(h.root, h.list);
            h.frame.showPrimaryAction(true); h.place();
            Rect with = relative(h.root, h.list);
            assertViewport(without, with, h.height);
            assertEquals("One real terminal extent; never a command", 1, h.list.getFooterViewsCount());
            assertTrue("Normal rows may paint through the floating action band", h.list.getClipToPadding());
            h.list.scrollListBy(h.rowHeight * 4); h.place();
            Rect button = relative(h.root, h.button);
            boolean middleCrosses = false;
            for (int i = 0; i < h.list.getChildCount(); i++) {
                View child = h.list.getChildAt(i);
                if (!(child.getTag() instanceof Integer)) continue;
                Rect r = relative(h.root, child);
                if (r.top < button.exactCenterY() && r.bottom > button.exactCenterY()) middleCrosses = true;
            }
            assertTrue("A real middle command traverses the Stop band", middleCrosses);
            verifyPaint(h.root, h.dock, "home-stop-middle-font" + font);
            int[] downs = {0};
            h.list.setOnTouchListener((v, e) -> { if (e.getActionMasked() == MotionEvent.ACTION_DOWN) downs[0]++; return false; });
            // The inset transcript and button share side edges; the rounded upper corner is
            // inside the list but outside the dock's painted/hit-tested circular corner.
            tap(h.root, button.left + 1f, button.top + 1f);
            assertEquals("Rounded cutout reaches the actual ListView", 1, downs[0]);
            assertEquals(0, h.actions);
            h.list.setOnTouchListener(null);
            scrollCommandsToEnd(h);
            assertLastCommandClear(h);
            save(h.root, "home-stop-last-font" + font + ".png");
            h.frame.applySafeInsets(Insets.of(11, 19, 23, 63)); h.inset = 63; h.place();
            h.frame.bindTheme(new ReverbEnvironment(h.context, true).getTheme()); h.place();
            assertEquals("Insets/theme update existing footer, not append another", 1, h.list.getFooterViewsCount());
            scrollCommandsToEnd(h); assertLastCommandClear(h);
            h.frame.showPrimaryAction(false); h.place();
            assertEquals("Route hide removes the owned footer", 0, h.list.getFooterViewsCount());
            h.frame.showPrimaryAction(true); h.place();
            assertEquals(1, h.list.getFooterViewsCount());
            ViewGroup slot = (ViewGroup) h.transcript.getParent();
            slot.removeView(h.transcript);
            ReverbCommandTranscriptList replacement = new ReverbCommandTranscriptList(h.context, () -> Unit.INSTANCE, () -> Unit.INSTANCE);
            replacement.setAdapter(new Rows(h.context, font, h.rowHeight));
            ReverbCommandTranscriptFrame next = new ReverbCommandTranscriptFrame(h.context, h.theme, replacement, "Empty");
            next.showEmpty(false); slot.addView(next, new FrameLayout.LayoutParams(-1, -1)); h.place();
            assertEquals("Replacement releases old list extent", 0, h.list.getFooterViewsCount());
            assertEquals("Replacement gets exactly one owned extent", 1, replacement.getFooterViewsCount());
            h.frame.showPrimaryAction(false); h.place(); assertEquals(0, replacement.getFooterViewsCount());
        }
    }

    @Test public void overviewNewTabOverlaysFullViewportAndLastCardClearsInsets() throws Exception {
        for (float font : new float[] {1f, 2f}) {
            ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
            Activity activity = controller.get(); controller.windowFocusChanged(true);
            Context context = configured(activity, font);
            FrameLayout root = new FrameLayout(activity);
            ReverbBrowserPanelTabs<String> panel = new ReverbBrowserPanelTabs<>(context, ReverbDesign.INSTANCE.theme(context, false), "Tabs", "Back", "New tab");
            Bitmap preview = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888); preview.eraseColor(0xff386a57);
            List<String> calls = new ArrayList<>();
            panel.setOnTabAction((key, action) -> { calls.add(action.name()); return Unit.INSTANCE; });
            List<ReverbBrowserPanelTab<String>> tabs = new ArrayList<>();
            for (int i = 0; i < 12; i++) tabs.add(new ReverbBrowserPanelTab<>("tab" + i, "Page " + i, null, preview, null, i == 0, "Current", "Close " + i, true));
            panel.bindTabs("12 tabs", tabs); panel.applySafeInsets(Insets.of(0, 0, 0, 31));
            if (font == 2f) panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            root.addView(panel, new FrameLayout.LayoutParams(-1, -1));
            int width = font == 2f ? 320 : 380, height = font == 2f ? 600 : 720;
            activity.setContentView(root, new ViewGroup.LayoutParams(width, height));
            Runnable place = () -> place(root, width, height);
            try {
                ScrollView scroll = descendants(panel, ScrollView.class).get(0);
                NativeBottomActionDock dock = descendants(panel, NativeBottomActionDock.class).get(0);
                ViewGroup grid = (ViewGroup) scroll.getChildAt(0);
                scroll.setBackground(new ProbePaint()); grid.setBackground(new ProbePaint());
                place.run(); Rect with = relative(root, scroll);
                dock.setVisibility(View.GONE); place.run(); Rect without = relative(root, scroll);
                assertEquals("New Tab never takes a vertical sibling row", without, with);
                assertEquals("Full available viewport reaches panel bottom", height, with.bottom);
                dock.setVisibility(View.VISIBLE); place.run();
                assertEquals(height - 31, relative(root, dock).bottom);
                scroll.scrollTo(0, 300); place.run();
                verifyPaint(root, dock, "tabs-middle-font" + font);
                Rect action = relative(root, dock.getAction());
                int beforeGutterDrag = scroll.getScrollY();
                dragUp(root, action.left - 3f, action.exactCenterY());
                assertTrue("Root gutter drag scrolls actual underlying viewport", scroll.getScrollY() > beforeGutterDrag);
                assertFalse(calls.contains("NEW"));
                tap(root, action.exactCenterX(), action.exactCenterY());
                assertEquals(1, calls.stream().filter("NEW"::equals).count());
                end(scroll, place);
                ReverbBrowserPanelSettingRow last = descendants(panel, ReverbBrowserPanelSettingRow.class).stream()
                    .filter(r -> "Page 11".contentEquals(r.getTitleView().getText())).findFirst().orElseThrow();
                View card = last; while (card.getParent() != grid) card = (View) card.getParent();
                assertClear(root, card, dock.getAction(), scroll);
                int terminalScroll = scroll.getScrollY();
                Rect terminalBounds = relative(root, card);
                save(root, "tabs-last-font" + font + ".png");
                assertEquals("Rendering does not advance an outstanding scroll animation", terminalScroll, scroll.getScrollY());
                assertEquals("Last card bounds unchanged by actual draw", terminalBounds, relative(root, card));
                System.out.println("FINAL_CARD font=" + font + " scroll=" + terminalScroll + " bounds=" + terminalBounds);
                assertClear(root, card, dock.getAction(), scroll);
            } finally { panel.close(); controller.pause().stop().destroy(); preview.recycle(); }
        }
    }

    private static final class Home implements AutoCloseable {
        final ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible();
        final Activity activity = controller.get(); final Context context; final ReverbTheme theme;
        final FrameLayout root = new FrameLayout(activity); final ScrollView scroll;
        final ReverbCommandTranscriptList list; final ReverbCommandTranscriptFrame transcript;
        final NativeMaterialButtonView button; final NativeBottomActionDock dock; final ReverbControlScreenFrame frame;
        final int width, height, rowHeight; int actions, inset = 31;
        Home(float font, boolean running) {
            context = configured(activity, font); ReverbEnvironment env = new ReverbEnvironment(context, false); theme = env.getTheme();
            width = font == 2f ? 320 : 380; height = font == 2f ? 600 : 720; rowHeight = Math.round(110 * font);
            scroll = new ScrollView(context); list = new ReverbCommandTranscriptList(context, () -> Unit.INSTANCE, () -> Unit.INSTANCE);
            transcript = new ReverbCommandTranscriptFrame(context, theme, list, "Empty"); transcript.showEmpty(false);
            button = new ReverbControlScreenSections(context, env).action(running ? "Stop" : "Start", true, () -> { actions++; return Unit.INSTANCE; });
            TextView header = new TextView(context); header.setText("Control"); header.setHeight(48);
            View settings = new View(context); settings.setVisibility(View.GONE);
            View onboarding = new View(context); onboarding.setVisibility(View.GONE);
            frame = new ReverbControlScreenFrame(context, theme, header, settings, scroll, transcript, onboarding, button);
            frame.getBrowserHost().setVisibility(View.GONE); frame.getContent().setBackground(new ProbePaint());
            scroll.setVisibility(running ? View.GONE : View.VISIBLE); transcript.setVisibility(running ? View.VISIBLE : View.GONE);
            frame.showPrimaryAction(false); frame.applySafeInsets(Insets.of(11, 19, 23, inset));
            dock = frame.getPrimaryActionDock(); root.addView(frame, new FrameLayout.LayoutParams(-1, -1));
            activity.setContentView(root, new ViewGroup.LayoutParams(width, height)); controller.windowFocusChanged(true);
            if (font == 2f) frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        }
        void place() { FloatingActionOverlayHostTest.place(root, width, height); }
        @Override public void close() { frame.showPrimaryAction(false); place(); frame.cancelTransition(); frame.closeOnboardingFooter(); button.close(); controller.pause().stop().destroy(); }
    }
    private static void scrollCommandsToEnd(Home h) {
        for (int i = 0; i < 200 && h.list.canScrollVertically(1); i++) { h.list.scrollListBy(Math.max(1, h.list.getHeight() / 3)); h.place(); }
        assertFalse("Manual ListView scroll reaches actual terminal extent", h.list.canScrollVertically(1));
    }
    private static void assertLastCommandClear(Home h) {
        int index = 19 - h.list.getFirstVisiblePosition(); assertTrue(index >= 0 && index < h.list.getChildCount());
        View command = h.list.getChildAt(index); assertEquals("Never substitute the footer for the final command", 19, command.getTag());
        assertClear(h.root, command, h.button, h.list);
    }
    private static final class Rows extends BaseAdapter {
        final Context context; final float font; final int height;
        Rows(Context c, float f, int h) { context = c; font = f; height = h; }
        public int getCount() { return 20; } public Object getItem(int p) { return p; } public long getItemId(int p) { return p; }
        public View getView(int p, View old, ViewGroup parent) { TextView v = row(context, p, font); v.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, height)); return v; }
    }
    private static TextView row(Context context, int index, float font) {
        TextView v = new TextView(context); v.setTag(index); v.setText("Command " + index + "\nSynthetic retained content"); v.setTextSize(16); v.setTextColor(0xff102020);
        v.setBackgroundColor(index % 2 == 0 ? 0xff8cceb0 : 0xff70b99b); v.setPadding(6, 6, 6, 6); return v;
    }
    private static Context configured(Activity a, float font) { Configuration c = new Configuration(a.getResources().getConfiguration()); c.fontScale = font; c.densityDpi = 160; return a.createConfigurationContext(c); }
    private static void assertViewport(Rect absent, Rect present, int bottom) { assertEquals(absent.left, present.left); assertEquals(absent.right, present.right); assertEquals(absent.top, present.top); assertTrue("Overlay must not steal viewport height", present.height() >= absent.height()); assertEquals(bottom, present.bottom); }
    private static void assertClear(ViewGroup root, View last, View button, View viewport) {
        Rect contentBounds = relative(root, last);
        Rect actionBounds = relative(root, button);
        Rect viewportBounds = relative(root, viewport);
        assertTrue("Entire final content visible " + contentBounds + " viewport=" + viewportBounds,
                contentBounds.top >= viewportBounds.top && contentBounds.bottom <= viewportBounds.bottom);
        assertTrue("Final content clears floating action " + contentBounds + " action=" + actionBounds,
                contentBounds.bottom < actionBounds.top);
    }
    private static void end(ScrollView scroll, Runnable place) { for (int i = 0; i < 200 && scroll.canScrollVertically(1); i++) { scroll.scrollBy(0, Math.max(1, scroll.getHeight() / 3)); place.run(); } assertFalse("Manual ScrollView terminal", scroll.canScrollVertically(1)); }
    private static void place(View root, int width, int height) { for (int i = 0; i < 3; i++) { root.measure(exact(width), exact(height)); root.layout(0, 0, width, height); } }
    private static void verifyPaint(ViewGroup root, NativeBottomActionDock dock, String name) throws Exception {
        Rect action = relative(root, dock.getAction()); Bitmap shown = render(root); dock.setVisibility(View.INVISIBLE); Bitmap behind = render(root); dock.setVisibility(View.VISIBLE);
        try {
            int[][] probes = {{action.left - 3, action.centerY()}, {action.right + 3, action.centerY()}, {action.centerX(), action.top - 3}, {action.left + 1, action.top + 1}};
            for (int[] p : probes) { assertTrue(p[0] >= 0 && p[0] < root.getWidth() && p[1] >= 0 && p[1] < root.getHeight()); int pixel = shown.getPixel(p[0], p[1]); assertEquals("Content remains painted outside the actual floating shape", behind.getPixel(p[0], p[1]), pixel); assertEquals("No erased window gutter", 255, pixel >>> 24); }
            write(shown, name + ".png"); System.out.println("PAINT " + name + " action=" + action + " viewport=" + root.getWidth() + "x" + root.getHeight());
        } finally { shown.recycle(); behind.recycle(); }
    }
    private static class ProbePaint extends Drawable {
        final Paint p = new Paint(); public void draw(Canvas c) { p.setColor(0xff609fbe); c.drawRect(getBounds(), p); p.setColor(0xff75b3ce); for (int y = 0; y < getBounds().bottom; y += 24) c.drawRect(0, y, getBounds().right, y + 10, p); }
        public void setAlpha(int a) {} public void setColorFilter(ColorFilter f) {} public int getOpacity() { return PixelFormat.OPAQUE; }
    }
    private static Bitmap render(View root) { Bitmap b = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888); root.draw(new Canvas(b)); return b; }
    private static void save(View root, String name) throws Exception { Bitmap b = render(root); try { write(b, name); } finally { b.recycle(); } }
    private static void write(Bitmap b, String name) throws Exception { String dir = System.getProperty("floating.test.output"); assertNotNull("Run-owned image output required", dir); try (FileOutputStream out = new FileOutputStream(new File(dir, name))) { assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out)); } }
    private static void tap(View root, float x, float y) {
        long down = SystemClock.uptimeMillis();
        sendFinger(root, down, MotionEvent.ACTION_DOWN, x, y);
        sendFinger(root, down, MotionEvent.ACTION_UP, x, y);
        frame(root);
    }

    private static void dragUp(View root, float x, float y) {
        long down = SystemClock.uptimeMillis();
        // Cancellation finishes this pass-through probe without starting a fling that could
        // move the viewport during the subsequent manual terminal-clearance render.
        int[] actions = { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL };
        for (int i = 0; i < actions.length; i++) {
            sendFinger(root, down, actions[i], x, y - Math.min(i, 2) * 70f);
            frame(root);
        }
    }

    private static void sendFinger(View root, long down, int action, float x, float y) {
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0;
        pointer.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords coordinates = new MotionEvent.PointerCoords();
        coordinates.x = x;
        coordinates.y = y;
        coordinates.pressure = 1;
        coordinates.size = 1;
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, 1,
                new MotionEvent.PointerProperties[] { pointer },
                new MotionEvent.PointerCoords[] { coordinates }, 0, 0, 1, 1, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            assertInputHost(root);
            root.dispatchTouchEvent(event);
            assertInputHost(root);
        } finally {
            event.recycle();
        }
    }

    private static void frame(View root) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        assertInputHost(root);
    }

    private static void assertInputHost(View root) {
        assertEquals("Fixed host width at dispatch", root.getLayoutParams().width, root.getWidth());
        assertEquals("Fixed host height at dispatch", root.getLayoutParams().height, root.getHeight());
        assertTrue("Owned host window focused at dispatch", root.hasWindowFocus());
    }
    private static int exact(int n) { return View.MeasureSpec.makeMeasureSpec(n, View.MeasureSpec.EXACTLY); }
    private static Rect relative(ViewGroup root, View child) {
        int[] rootLocation = new int[2];
        int[] childLocation = new int[2];
        root.getLocationInWindow(rootLocation);
        child.getLocationInWindow(childLocation);
        int left = childLocation[0] - rootLocation[0];
        int top = childLocation[1] - rootLocation[1];
        return new Rect(left, top, left + child.getWidth(), top + child.getHeight());
    }
    private static <T> List<T> descendants(View root, Class<T> type) { List<T> out=new ArrayList<>(); if(type.isInstance(root))out.add(type.cast(root)); if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)out.addAll(descendants(((ViewGroup)root).getChildAt(i),type)); return out; }
}
