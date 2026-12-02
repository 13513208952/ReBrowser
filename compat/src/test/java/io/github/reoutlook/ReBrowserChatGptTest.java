package io.github.reoutlook;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

import android.app.Activity;
import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Environment;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSession.NavigationDelegate;
import org.mozilla.geckoview.WebResponse;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalTime;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public final class ReBrowserChatGptTest {
    private static final String CHAT = "https://chatgpt.com/c/current";
    private static final String BLOB = "blob:https://chatgpt.com/report";
    private static final String ATTACHMENT = "https://files.example/report?signature=opaque";

    @Test public void httpAndBlobResponsesSaveTheOriginalBytesToDownloads() throws Exception {
        ContentResolver resolver = RuntimeEnvironment.getApplication().getContentResolver();
        ShadowContentResolver shadow = shadowOf(resolver);
        Uri downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        byte[] payload = new byte[65539];
        payload[payload.length - 1] = 7;
        String[] sources = {ATTACHMENT, BLOB};
        for (int i = 0; i < sources.length; i++) {
            shadow.setNextDatabaseIdForInserts(i);
            Uri entry = ContentUris.withAppendedId(downloads, i + 1);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            shadow.registerOutputStream(entry, output);
            WebResponse response = new WebResponse.Builder(sources[i])
                    .header("Content-Disposition", "attachment; filename=\"report.csv\"")
                    .header("Content-Type", "text/csv; charset=utf-8")
                    .body(new ByteArrayInputStream(payload)).build();

            assertEquals(entry, ReBrowserChatGptDownloads.save(resolver, response));
            assertArrayEquals(payload, output.toByteArray());
            ContentValues inserted = shadow.getInsertStatements().get(i).getContentValues();
            assertEquals("report.csv", inserted.getAsString(MediaStore.Downloads.DISPLAY_NAME));
            assertEquals("text/csv", inserted.getAsString(MediaStore.Downloads.MIME_TYPE));
            assertEquals(Environment.DIRECTORY_DOWNLOADS, inserted.getAsString(MediaStore.Downloads.RELATIVE_PATH));
            assertEquals(Integer.valueOf(1), inserted.getAsInteger(MediaStore.Downloads.IS_PENDING));
            assertEquals(Integer.valueOf(0), shadow.getUpdateStatements().get(i)
                    .getContentValues().getAsInteger(MediaStore.Downloads.IS_PENDING));
        }
    }

    @Test public void interruptedDownloadIsRemovedAndNotPublished() {
        ContentResolver resolver = RuntimeEnvironment.getApplication().getContentResolver();
        ShadowContentResolver shadow = shadowOf(resolver);
        shadow.setNextDatabaseIdForInserts(0);
        Uri downloads = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri entry = ContentUris.withAppendedId(downloads, 1);
        shadow.registerOutputStream(entry, new ByteArrayOutputStream());
        InputStream interrupted = new InputStream() {
            @Override public int read() throws IOException { throw new IOException("connection closed"); }
        };
        WebResponse response = new WebResponse.Builder(ATTACHMENT).body(interrupted).build();

        IOException failure = assertThrows(IOException.class, () -> ReBrowserChatGptDownloads.save(resolver, response));
        assertEquals("connection closed", failure.getMessage());
        assertEquals(java.util.List.of(entry), shadow.getDeletedUris());
        assertTrue(shadow.getUpdateStatements().isEmpty());
    }

    @Test public void refreshAndReentryDiscardPopupsWithoutMovingTheMainPage() {
        // Exercise the real delegates and refresh view without opening a native Gecko runtime.
        ReBrowserTabletSiteActivity.ChatGpt activity = Robolectric.buildActivity(
                ReBrowserTabletSiteActivity.ChatGpt.class).get();
        GeckoSession main = ReflectionHelpers.callInstanceMethod(activity, "newPage");
        ReflectionHelpers.setField(activity, "mainPage", main);
        ReflectionHelpers.setField(activity, "resumed", true);
        ArrayDeque<GeckoSession> presented = ReflectionHelpers.getField(activity, "pages");
        presented.push(main);

        GeckoSession first = result(main.getNavigationDelegate().onNewSession(main, ATTACHMENT));
        assertSame(main, presented.peek());
        assertEquals(AllowOrDeny.ALLOW, decision(first, ATTACHMENT));
        FrameLayout controls = new FrameLayout(activity);
        ReflectionHelpers.callInstanceMethod(activity, "addChatGptRefresh", from(FrameLayout.class, controls));
        ((ImageView) controls.getChildAt(0)).performClick();
        assertEquals(AllowOrDeny.DENY, decision(first, ATTACHMENT));
        assertSame(main, presented.peek());

        GeckoSession second = result(main.getNavigationDelegate().onNewSession(main, BLOB));
        assertEquals(AllowOrDeny.ALLOW, decision(second, BLOB));
        activity.onNewIntent(new Intent(Intent.ACTION_MAIN));
        assertEquals(AllowOrDeny.DENY, decision(second, BLOB));
        assertEquals(AllowOrDeny.ALLOW, decision(main, CHAT));
        assertEquals(1, presented.size());
        assertSame(main, presented.peek());
    }

    @Test public void scheduledColorsPaintInsetsAndSwitchBothSystemBarIconContrasts() {
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        // Robolectric prepares the original activity decor eagerly; exercise a fresh PhoneWindow.
        Window window = ReflectionHelpers.callConstructor(activity.getWindow().getClass(),
                from(Context.class, activity));
        ReflectionHelpers.setField(activity, "mWindow", window);
        assertNull(window.peekDecorView());
        FrameLayout root = new FrameLayout(activity);
        WindowStyling.apply(activity, root);
        // Both tablet apps style a cold window before installing their content.
        ReBrowserTabletSiteActivity.paintChatGptInsets(window, root, true);
        window.setContentView(root);
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        assertEquals(0, window.getInsetsController().getSystemBarsAppearance() & lightBars);
        for (int hour : new int[] {6, 18}) {
            boolean dark = ReBrowserTabletSiteActivity.darkHours(LocalTime.of(hour, hour == 6 ? 30 : 0));
            ReBrowserTabletSiteActivity.paintChatGptInsets(window, root, dark);
            assertEquals(hour == 18 ? 0xFF212121 : Color.WHITE,
                    ((ColorDrawable) root.getBackground()).getColor());
            assertEquals(hour == 18 ? 0 : lightBars, window.getInsetsController()
                    .getSystemBarsAppearance() & lightBars);
        }
        assertTrue(ReBrowserTabletSiteActivity.darkHours(LocalTime.of(6, 29)));
        assertFalse(ReBrowserTabletSiteActivity.darkHours(LocalTime.of(17, 59)));
    }

    private static AllowOrDeny decision(GeckoSession page, String uri) {
        NavigationDelegate.LoadRequest request = ReflectionHelpers.callConstructor(
                NavigationDelegate.LoadRequest.class, from(String.class, uri), from(String.class, CHAT),
                from(int.class, NavigationDelegate.TARGET_WINDOW_CURRENT), from(int.class, 0),
                from(boolean.class, false), from(boolean.class, false));
        return result(page.getNavigationDelegate().onLoadRequest(page, request));
    }

    private static <T> T result(GeckoResult<T> pending) {
        AtomicReference<T> value = new AtomicReference<>();
        pending.accept(value::set);
        shadowOf(Looper.getMainLooper()).idle();
        return value.get();
    }
}
