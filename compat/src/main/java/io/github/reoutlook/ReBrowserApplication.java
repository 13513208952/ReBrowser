package io.github.reoutlook;

/** Applies the device-dependent launcher defaults before any browser UI exists. */
public final class ReBrowserApplication extends android.app.Application {
    @Override public void onCreate() {
        super.onCreate();
        try {
            ReBrowserTabletApp.deviceTypeChanged(this);
        } catch (RuntimeException error) {
            android.util.Log.w("ReBrowser", "Launcher defaults unavailable: " + error.getClass().getSimpleName());
        }
    }
}
