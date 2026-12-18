package io.rebrowser;

import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.*;

import static android.view.ViewGroup.LayoutParams.*;
import io.rebrowser.Workspace.Tab;
import io.rebrowser.Workspace.Space;
import org.json.*;
import java.lang.ref.WeakReference;

public final class Browser extends SessionScreen {
    Workspace book;
    BrowserUi ui;
    private final LinkedHashMap<Tab,Live> live=new LinkedHashMap<>(8,.75f,true);
    private View content;
    private boolean home;
    private static volatile WeakReference<Browser> instance=new WeakReference<>(null);
    private volatile String snapshot;
    private final Map<Tab,String> ids=new WeakHashMap<>();
    private void publish(){
        JSONArray tabs=new JSONArray();
        try{
            for(Space space:book.spaces)for(int i=0;i<space.tabs.size();i++){
                Tab t=space.tabs.get(i);
                tabs.put(new JSONObject().put("key",ids.computeIfAbsent(t,k->UUID.randomUUID().toString()))
                    .put("space",space.name.substring(0,Math.min(48,space.name.length()))).put("index",i+1)
                    .put("active",t==tab()).put("parked",space.parked).put("temporary",space.temporary));
                if(tabs.length()>=128){snapshot=tabs.toString();return;}
            }
        }catch(JSONException e){throw new IllegalStateException(e);}
        snapshot=tabs.toString();
    }
    static JSONObject remote(String op,JSONObject request)throws JSONException{
        Browser browser=instance.get();
        String saved=browser==null?null:browser.snapshot;
        if(saved==null)throw new IllegalArgumentException("请先打开浏览器");
        JSONArray tabs=new JSONArray(saved);
        if(op.equals("workspaces"))return new JSONObject().put("tabs",tabs);
        String key=request.getString("key");
        for(int i=0;i<tabs.length();i++){
            if(!key.equals(tabs.getJSONObject(i).getString("key")))continue;
            browser.runOnUiThread(()->{
                if(browser.isDestroyed()||browser.blocked)return;
                for(Space space:browser.book.spaces)for(int j=0;j<space.tabs.size();j++){
                    if(key.equals(browser.ids.get(space.tabs.get(j)))){
                        space.parked=false;space.index=j;browser.book.current=space;browser.draw();return;
                    }
                }
            });
            return new JSONObject().put("queued",true);
        }
        throw new IllegalArgumentException("标签已失效，请刷新");
    }
    String module(){return "browser";}
    Tab tab(){return book.current.tab();}
    String searchEngine(){return prefs.getString("search","bing");}
    void search(String input){String url=BrowserRules.address(input,searchEngine());if(!url.isEmpty())navigate(url);}
    protected void onCreate(Bundle saved){
        super.onCreate(saved);
        edgeToEdge();
        book=new Workspace(prefs);ui=new BrowserUi(this);
        Platform.browser=Browser::remote;
        instance=new WeakReference<>(this);
        if(saved==null)incoming(getIntent());
    }
    protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);incoming(i);if(!blocked)draw();}
    private void incoming(Intent i){
        if("io.rebrowser.APPS".equals(i.getAction())){ui.dismiss();ui.open(Route.Apps);return;}
        if(Intent.ACTION_VIEW.equals(i.getAction())&&BrowserRules.web(i.getDataString())){
            ui.dismiss();book.current.add(i.getDataString());
        }
    }
    private final class Live extends Page {
        final Tab owner;
        String last;
        int progress;
        String verifiedHost="";
        public void securityChanged(String host){
            verifiedHost=host;
            if(engine!=null&&tab()==owner&&!home)ui.security(host);
        }
        Live(Space s,Tab tab){
            owner=tab;
            engine=Backend.factory.open(this,s.id,s.temporary,"");
            engine.settings(owner.desktop,js);
            ViewCompat.setOnApplyWindowInsetsListener(content(), (view, insets) -> {
                var safe=insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
                view.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets.inset(safe.left,safe.top,safe.right,safe.bottom);
            });
        }
        public void location(String url){
            if(engine==null)return;
            last=url;
            if(owner.url.isEmpty())return;
            if(tab()==owner){book.visit(url);ui.location(url);}
            else owner.url=url;
        }
        public void progress(int value){progress=value;if(engine!=null&&tab()==owner&&!home)ui.progress(value);}
    }
    void navigate(String url){
        tab().url=url;
        Live page=live.get(tab());
        if(page!=null){page.securityChanged("");page.engine.load(url);}
        draw();
    }
    void homepage(){if(home)return;tab().url="";draw();}
    void newTab(){book.current.add("");draw();}
    void closeTab(Space space,Tab target){
        int index=space.tabs.indexOf(target);
        if(index<0)return;
        Live page=live.remove(target);if(page!=null)page.destroy();
        space.remove(index);book.save();draw();
    }
    void unload(Space space){for(Tab t:space.tabs){Live page=live.remove(t);if(page!=null)page.destroy();}}
    void action(String name){
        Live p=live.get(tab());
        switch(name){
            case "back" -> { if(!home&&(p==null||!p.engine.back()))homepage(); }
            case "forward" -> { if(p!=null){if(home&&p.last!=null){tab().url=p.last;draw();}else if(!home)p.engine.forward();} }
            case "refresh" -> {if(!home&&p!=null)p.engine.reload();else draw();}
            case "desktop" -> {tab().desktop=!tab().desktop;if(p!=null){p.engine.settings(tab().desktop,js);p.engine.reload();}note(tab().desktop?"已启用桌面网站":"已恢复移动网站");}
            case "share" -> {if(home){note("请先打开网页");return;}startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,tab().url),"分享网页"));}
            case "star" -> {if(home){note("请先打开网页");return;}if(book.stars.remove(tab().url))note("已取消收藏");else{book.stars.add(0,tab().url);note("已收藏");}book.save();}
        }
    }
    void draw(){
        if(blocked)return;
        publish();
        home=tab().url.isEmpty();
        Live page=null;
        if(!home){
            page=live.get(tab());
            if(page==null){
                page=new Live(book.current,tab());
                live.put(tab(),page);page.engine.load(tab().url);
            }
        }
        View chrome=ui.getView();
        if(chrome.getParent()==null){frame.removeAllViews();frame.addView(chrome);}
        View next=page==null?null:page.content();
        if(content!=next&&content!=null)detach(content);
        content=next;
        if(content!=null){
            FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT);
            params.topMargin=dp(52);
            if(content.getParent()==null)frame.addView(content,0,params);
            else content.setLayoutParams(params);
        }
        chrome.setVisibility(View.VISIBLE);
        ui.security(page==null?"":page.verifiedHost);
        ui.render(page==null?100:page.progress);
        applyPolicy();
    }
    private void evict(int limit){
        Iterator<Map.Entry<Tab,Live>> it=live.entrySet().iterator();
        while(live.size()>limit&&it.hasNext()){
            var e=it.next();if(e.getKey()==tab()&&!home)continue;it.remove();e.getValue().destroy();
        }
    }
    void applyPolicy(){
        evict(sessionLimit);
        for(Live p:live.values()){
            boolean visible=resumed&&!home&&p.owner==tab();p.engine.active(visible);p.engine.settings(p.owner.desktop,js);
        }
    }
    void trim(){evict(1);io.rebrowser.ui.WallpaperKt.trimPhotos();}
    void release(){snapshot=null;content=null;ui.dismiss();for(Live p:live.values())p.destroy();live.clear();}
    protected void onPause(){super.onPause();book.save();}
    public void onBackPressed(){if(endVideo()||ui.back())return;if(!home&&!blocked)action("back");else moveTaskToBack(true);}
}
