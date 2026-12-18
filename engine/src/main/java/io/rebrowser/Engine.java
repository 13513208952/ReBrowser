package io.rebrowser;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import java.io.InputStream;
import java.util.function.Consumer;

/** One live rendering session. Its data boundary belongs to the workspace, not the tab. */
public interface Engine {
    interface Host {
        Context context();
        void crashed();
        void location(String url);
        void progress(int percent);
        void loadStarted(String url);
        void loadFinished();
        void loadFailed(String url,String reason);
        default void securityChanged(String verifiedHost){}
        void pick(String[] types, boolean multiple, Consumer<Uri[]> callback);
        void download(String url, String mime, String disposition, InputStream content);
        void fullScreen(boolean enter, Runnable exit);
        void error(String reason);
        default boolean allow(String address){return BrowserRules.web(address);}
        default void event(String source,String json){}
    }
    interface Factory {
        Engine open(Host host, String profile, boolean temporary, String site);
        void forget(android.content.Context context,String profile);
        String name();
    }
    View view();
    void settings(boolean desktop, boolean javascript);
    void viewport(boolean desktop);
    void send(String command);
    void load(String url);
    void replace(String url);
    void reload();
    boolean back();
    boolean forward();
    void active(boolean active);
    void close();
}
