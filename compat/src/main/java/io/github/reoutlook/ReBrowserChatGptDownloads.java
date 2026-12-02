package io.github.reoutlook;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import org.mozilla.geckoview.WebResponse;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Saves the original Gecko response, including authenticated and blob responses. */
final class ReBrowserChatGptDownloads {
    private static final Executor IO = Executors.newFixedThreadPool(2);

    private ReBrowserChatGptDownloads() {}

    static void saveAsync(Context context, WebResponse response, Consumer<Boolean> completion) {
        IO.execute(() -> {
            try {
                save(context.getContentResolver(), response);
            } catch (IOException | RuntimeException failure) {
                Log.w("ReBrowser", "ChatGPT download failed: " + failure.getClass().getSimpleName());
                completion.accept(false);
                return;
            }
            completion.accept(true);
        });
    }

    static Uri save(ContentResolver resolver, WebResponse response) throws IOException {
        Uri uri = null;
        boolean published = false;
        try {
            try (InputStream body = response.body) {
                if (body == null) throw new IOException("Missing download body");
                String type = ReBrowserDownloads.normalizeMime(response.headers.get("content-type"));
                String name = ReBrowserDownloads.safeFileName(response.uri,
                        response.headers.get("content-disposition"), type);
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                values.put(MediaStore.Downloads.MIME_TYPE, type);
                values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        values);
                if (uri == null) throw new IOException("Cannot create download");
                try (OutputStream output = resolver.openOutputStream(uri, "w")) {
                    if (output == null) throw new IOException("Cannot open download");
                    byte[] buffer = new byte[64 * 1024];
                    for (int count; (count = body.read(buffer)) != -1; ) output.write(buffer, 0, count);
                }
            }
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) == 0) throw new IOException("Cannot publish download");
            published = true;
            return uri;
        } finally {
            if (!published && uri != null) resolver.delete(uri, null, null);
        }
    }
}
