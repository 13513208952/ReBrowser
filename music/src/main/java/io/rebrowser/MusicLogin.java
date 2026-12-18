package io.rebrowser;

import android.net.Uri;
import android.view.Gravity;
import android.widget.FrameLayout;

/** The only visible browser in ReMusic. No player, song data or credentials cross this activity. */
public final class MusicLogin extends WebTask {
    private static final String RETURN = "https://music.163.com/st/webplayer";
    String module() { return "music"; }
    boolean desktop() { return getIntent().getBooleanExtra("qr", false) && tablet() && landscape() && !isInMultiWindowMode(); }
    String startUrl() {
        return (desktop() ? "https://music.163.com/login?targetUrl=" : "https://y.music.163.com/m/login?redirect_url=") + Uri.encode(RETURN);
    }
    boolean allowUrl(String url) {
        if (!Sites.trusted("music", url)) return false;
        Uri uri = Uri.parse(url);
        return "music.163.com".equals(uri.getHost()) || "/m/login".equals(uri.getEncodedPath());
    }
    void opened(String url) {
        if (allowUrl(url) && "/st/webplayer".equals(Uri.parse(url).getEncodedPath())) tools();
    }
    private boolean qr;
    void configure() {
        super.configure();
        boolean before = qr;
        qr = desktop();
        page.engine.viewport(qr);
        if (before && !qr) page.engine.replace(startUrl());
    }
    void decorate() {
        var bar = box(true);
        bar.setBackgroundColor(paper);
        bar.addView(pill("取消", this::finish));
        bar.addView(pill("完成登录", this::tools));
        bar.setGravity(Gravity.CENTER);
        frame.addView(bar, new FrameLayout.LayoutParams(-1, dp(54), Gravity.BOTTOM));
        ((FrameLayout.LayoutParams)frame.getChildAt(0).getLayoutParams()).bottomMargin = dp(54);
    }
    void tools() { setResult(RESULT_OK); finish(); }
    public void onBackPressed() { finish(); }
}
