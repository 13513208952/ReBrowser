package io.rebrowser;

import android.content.*;
import android.os.IBinder;
import android.os.Bundle;
import androidx.lifecycle.Lifecycle;
import androidx.activity.result.contract.ActivityResultContracts;

public final class Music extends SessionScreen {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        edgeToEdge();
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (player != null && getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
            player.getCatalog().refreshOnEntry();
    }
    private boolean bound;
    private PlayerService player;
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound || blocked) return;
            player = ((PlayerService.Connection)binder).getService();
            frame.removeAllViews();
            frame.addView(MusicUiKt.musicView(Music.this, player));
        }
        public void onServiceDisconnected(ComponentName name) { player = null; }
    };
    private final androidx.activity.result.ActivityResultLauncher<Intent> signIn = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> {
            if (result.getResultCode() == RESULT_OK && player != null) player.getCatalog().refreshOnEntry();
        });
    void login(boolean qr) {
        player.getCatalog().disconnect();
        signIn.launch(new Intent(this, MusicLogin.class).putExtra("qr", qr));
    }
    String module() { return "music"; }
    void draw() {
        if (!bound) bound = bindService(new Intent(this, PlayerService.class), connection, BIND_AUTO_CREATE);
        if (!bound) note("无法连接本地播放器");
    }
    void applyPolicy() { /* Service observes policy even when the activity is gone. */ }
    void release() {
        if (bound) unbindService(connection);
        bound = false;
        player = null;
    }
}
