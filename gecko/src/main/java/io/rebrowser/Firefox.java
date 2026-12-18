package io.rebrowser;

import android.view.View;
import org.mozilla.geckoview.*;
import org.mozilla.geckoview.GeckoSession.*;
import java.util.List;

final class Firefox implements Engine, NavigationDelegate, ProgressDelegate, ContentDelegate, PromptDelegate {
    static final class Factory implements Engine.Factory {
        private GeckoRuntime runtime;
        private GeckoResult<WebExtension> extension;
        private void initialize(android.content.Context context) {
            if (runtime!=null) return;
            GeckoRuntimeSettings settings = new GeckoRuntimeSettings.Builder().remoteDebuggingEnabled(false).build();
            runtime = GeckoRuntime.create(context.getApplicationContext(),settings);
        }
        public Engine open(Host host, String profile, boolean temporary, String site) {
            initialize(host.context());
            if (!site.isEmpty() && extension==null)
                extension=runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/sites/","sites@rebrowser.local");
            return new Firefox(host,profile,temporary,site,this);
        }
        public String name() { return "GeckoView"; }
        public void forget(android.content.Context context,String id) {
            initialize(context);
            runtime.getStorageController().clearDataForSessionContext(id);
        }
    }
    private final Host host;
    private final GeckoSession session;
    private final GeckoView view;
    private boolean prev, next, closed, ready;
    private GeckoSession.Loader queued;
    private WebExtension.Port port;
    private final String site;
    private Firefox(Host host,String profile,boolean temporary,String site,Factory factory) {
        this.host=host;
        this.site=site;
        session = new GeckoSession(new GeckoSessionSettings.Builder().contextId(profile)
                .usePrivateMode(temporary).suspendMediaWhenInactive(true).build());
        view = host.context() instanceof android.app.Activity ? new GeckoView(host.context()) : null;
        session.setNavigationDelegate(this);
        session.setProgressDelegate(this);
        session.setContentDelegate(this);
        session.setPromptDelegate(this);
        session.open(factory.runtime);
        if (view!=null) view.setSession(session);
        else session.setActive(true);
        if (site.equals("music")) session.setMediaSessionDelegate(new MediaSession.Delegate() {
            public void onActivated(GeckoSession s, MediaSession media) { media.muteAudio(true); }
            public void onPlay(GeckoSession s, MediaSession media) { media.pause(); }
        });
        ready=site.isEmpty();
        if (!ready) factory.extension.accept(ext -> {
            if (closed) return;
            session.getWebExtensionController().setMessageDelegate(ext,new WebExtension.MessageDelegate(){
                public GeckoResult<Object> onMessage(String name,Object data,WebExtension.MessageSender sender) {
                    return GeckoResult.fromValue(!closed && sender.session==session && sender.isTopLevel() && Sites.trusted(site,sender.url)?site:"");
                }
                public void onConnect(WebExtension.Port channel){
                    if(closed||channel.sender.session!=session||!channel.sender.isTopLevel()||!Sites.trusted(site,channel.sender.url)){channel.disconnect();return;}
                    port=channel;
                    Diagnostics.history.add(site,Diagnostics.Event.BRIDGE_CONNECTED);
                    channel.setDelegate(new WebExtension.PortDelegate(){
                        public void onPortMessage(Object message,WebExtension.Port from){
                            if(!closed&&from==port&&message instanceof org.json.JSONObject data)
                                host.event(from.sender.url,data.toString());
                        }
                        public void onDisconnect(WebExtension.Port from){
                            if(port==from){port=null;Diagnostics.history.add(site,Diagnostics.Event.BRIDGE_CLOSED);}
                        }
                    });
                }
            },"layout");
            flush();
        },error -> { if (!closed) { host.error("站点布局加载失败："+error.getMessage()); flush(); } });
    }
    private void flush() { ready=true; if (queued!=null) { session.load(queued); queued=null; } }
    public void onLocationChange(GeckoSession s,String url,List<PermissionDelegate.ContentPermission> p,Boolean gesture) {
        if (!closed && BrowserRules.web(url)) host.location(url);
    }
    public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,LoadRequest request) {
        return GeckoResult.fromValue(host.allow(request.uri) || "about:blank".equals(request.uri) ? AllowOrDeny.ALLOW : AllowOrDeny.DENY);
    }
    public GeckoResult<GeckoSession> onNewSession(GeckoSession s,String url) {
        if (!closed && view!=null && host.allow(url)) view.post(()->{if (!closed) load(url);});
        return null;
    }
    public void onCanGoBack(GeckoSession s, boolean value) { prev=value; }
    public void onCanGoForward(GeckoSession s, boolean value) { next=value; }
    public void onProgressChange(GeckoSession s,int percent) { if (!closed) host.progress(percent); }
    public void onPageStart(GeckoSession s,String url) {
        if(closed)return;
        host.securityChanged("");
        if(BrowserRules.web(url))host.loadStarted(url);
    }
    public void onSecurityChange(GeckoSession s,SecurityInformation info) {
        if(closed)return;
        boolean secure=info.isSecure&&!info.isException&&info.mixedModeActive!=SecurityInformation.CONTENT_LOADED;
        host.securityChanged(secure&&info.host!=null?info.host:"");
    }
    public void onFirstContentfulPaint(GeckoSession s) {
        if(closed)return;
        Diagnostics.history.add(site.isEmpty()?"browser":site,Diagnostics.Event.PAINT);
        host.loadFinished();
    }
    public void onPageStop(GeckoSession s,boolean success) {
        if(closed)return;
        host.progress(100);
        if(success)host.loadFinished();
    }
    public GeckoResult<String> onLoadError(GeckoSession s,String url,WebRequestError error) {
        if(closed||!host.allow(url))return null;
        String reason=switch(error.code){
            case WebRequestError.ERROR_UNKNOWN_HOST -> "找不到网站地址";
            case WebRequestError.ERROR_NET_TIMEOUT -> "连接超时";
            case WebRequestError.ERROR_OFFLINE -> "当前网络不可用";
            case WebRequestError.ERROR_CONNECTION_REFUSED -> "网站拒绝连接";
            case WebRequestError.ERROR_NET_INTERRUPT, WebRequestError.ERROR_NET_RESET -> "连接已中断";
            case WebRequestError.ERROR_REDIRECT_LOOP -> "网页重定向次数过多";
            default -> switch(error.category){
                case WebRequestError.ERROR_CATEGORY_SECURITY -> "无法建立安全连接";
                case WebRequestError.ERROR_CATEGORY_SAFEBROWSING -> "已拦截不安全的网页";
                case WebRequestError.ERROR_CATEGORY_PROXY -> "代理连接失败";
                default -> "网页加载失败";
            };
        };
        host.securityChanged("");
        host.loadFailed(url,reason);
        return null;
    }
    public void onFullScreen(GeckoSession s,boolean on) { if (!closed) host.fullScreen(on,s::exitFullScreen); }
    public void onExternalResponse(GeckoSession s,WebResponse r) {
        host.download(r.uri,r.headers.get("Content-Type"),r.headers.get("Content-Disposition"),r.body);
    }
    public GeckoResult<PromptResponse> onFilePrompt(GeckoSession s,FilePrompt prompt) {
        GeckoResult<PromptResponse> out=new GeckoResult<>();
        boolean many=prompt.type==FilePrompt.Type.MULTIPLE;
        host.pick(prompt.mimeTypes,many,uris -> out.complete(uris==null?prompt.dismiss():
                many?prompt.confirm(host.context(),uris):prompt.confirm(host.context(),uris[0])));
        return out;
    }
    public void onCrash(GeckoSession s) { if (!closed) host.crashed(); }
    public View view() { return view; }
    public void settings(boolean desktop,boolean js) {
        GeckoSessionSettings cfg=session.getSettings();
        if(cfg.getAllowJavascript()!=js)cfg.setAllowJavascript(js);
        int mode=desktop?GeckoSessionSettings.USER_AGENT_MODE_DESKTOP:GeckoSessionSettings.USER_AGENT_MODE_MOBILE;
        if(cfg.getUserAgentMode()!=mode)cfg.setUserAgentMode(mode);
        if(!site.equals("music")&&!site.equals("rain"))viewport(desktop);
    }
    public void viewport(boolean desktop){
        int mode=desktop?GeckoSessionSettings.VIEWPORT_MODE_DESKTOP:GeckoSessionSettings.VIEWPORT_MODE_MOBILE;
        if(session.getSettings().getViewportMode()!=mode)session.getSettings().setViewportMode(mode);
    }
    public void send(String command){
        if(port!=null&&!closed)try{port.postMessage(new org.json.JSONObject(command));}
        catch(org.json.JSONException bad){throw new IllegalArgumentException(bad);}
    }
    public void load(String url) { navigate(new GeckoSession.Loader().uri(url)); }
    public void replace(String url) {
        if(view!=null)view.coverUntilFirstPaint(android.graphics.Color.WHITE);
        navigate(new GeckoSession.Loader().uri(url).flags(GeckoSession.LOAD_FLAGS_REPLACE_HISTORY));
    }
    private void navigate(GeckoSession.Loader loader) {
        if(ready)session.load(loader);else queued=loader;
    }
    public void reload() { session.reload(); }
    public boolean back() { if (prev) session.goBack(); return prev; }
    public boolean forward() { if (next) session.goForward(); return next; }
    public void active(boolean active) { session.setActive(active); }
    public void close() { closed=true; if(view!=null)view.releaseSession(); session.close(); }
}
