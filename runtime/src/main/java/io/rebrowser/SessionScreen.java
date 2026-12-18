package io.rebrowser;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.URLUtil;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.*;

abstract class SessionScreen extends Surface {
    abstract String module();
    abstract void draw();
    abstract void release();
    abstract void applyPolicy();
    private Consumer<Uri[]> picker;
    private Runnable exit;
    boolean resumed, blocked, js=true, downloads=true;
    int sessionLimit=3;
    private int releaseGeneration=-1;
    final ContentObserver changes=new ContentObserver(new Handler(Looper.getMainLooper())) {
        public void onChange(boolean self) { if (!isDestroyed()) refreshPolicy(); }
    };
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getContentResolver().registerContentObserver(Platform.uri(this),true,changes);
    }
    protected void onResume(){super.onResume();resumed=true;refreshPolicy();}
    protected void onPause(){resumed=false;applyPolicy();super.onPause();}
    private void refreshPolicy(){
        Bundle state=Platform.policy(this,module());
        boolean before=blocked;
        int generation=state.getInt("release");
        boolean released=releaseGeneration>=0&&releaseGeneration!=generation;
        releaseGeneration=generation;
        blocked=!state.getBoolean("enabled");
        js=state.getBoolean("javascript"); downloads=state.getBoolean("downloads"); sessionLimit=state.getInt("limit",3);
        if(blocked){
            endVideo();release();frame.removeAllViews();bars(false);
            LinearLayout box=box(false);box.setGravity(Gravity.CENTER);
            box.addView(text("此模块已被管理员暂停",18,ink));
            box.addView(pill("设备管理",()->startActivity(Platform.admin(this))));frame.addView(box);
        } else if(released){
            endVideo();release();frame.removeAllViews();bars(false);
            LinearLayout body=box(false);body.setGravity(Gravity.CENTER);
            body.addView(text("会话资源已释放",18,ink));body.addView(pill("重新打开",this::draw));frame.addView(body);
        } else if(before||frame.getChildCount()==0)draw();
        applyPolicy();
    }
    public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);colors();if(!blocked&&exit==null)draw();}
    protected void onDestroy(){getContentResolver().unregisterContentObserver(changes);endVideo();release();if(picker!=null)picker.accept(null);super.onDestroy();}
    public void onTrimMemory(int level){super.onTrimMemory(level);if(level>=TRIM_MEMORY_UI_HIDDEN&&!resumed)trim();}
    void trim(){}
    abstract class Page implements Engine.Host {
        Engine engine;
        private final FrameLayout surface=new FrameLayout(SessionScreen.this);
        private View notice;
        private Runnable pending;
        FrameLayout content(){
            if(engine.view().getParent()==null)surface.addView(engine.view(),0,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
            return surface;
        }
        private void clearNotice(){
            if(pending!=null){frame.removeCallbacks(pending);pending=null;}
            if(notice!=null){surface.removeView(notice);notice=null;}
        }
        private void showNotice(String url,String error){
            pending=null;
            notice=io.rebrowser.ui.LoadNoticeKt.loadNotice(SessionScreen.this,Uri.parse(url).getHost(),error,()->{
                clearNotice();
                engine.load(url);
            },this::clearNotice);
            surface.addView(notice,new FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        }
        public void loadStarted(String url){
            Diagnostics.history.add(module(),Diagnostics.Event.LOAD);
            clearNotice();
            pending=()->showNotice(url,null);
            frame.postDelayed(pending,750);
        }
        public void loadFinished(){clearNotice();}
        public void loadFailed(String url,String reason){
            Diagnostics.history.add(module(),Diagnostics.Event.LOAD_FAILED);
            clearNotice();showNotice(url,reason);
        }
        public Context context(){return SessionScreen.this;}
        public void crashed(){recreate();}
        public void progress(int percent){}
        public void error(String reason){Diagnostics.history.add(module(),Diagnostics.Event.ENGINE_ERROR);note(reason);}
        public void pick(String[] types,boolean many,Consumer<Uri[]> cb){
            if(picker!=null){cb.accept(null);return;}
            Intent action=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            if(types!=null&&types.length>0&&types[0].contains("/"))action.putExtra(Intent.EXTRA_MIME_TYPES,types);
            action.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,many);picker=cb;
            try {startActivityForResult(action,41);}catch(ActivityNotFoundException e){picker=null;cb.accept(null);note("无法打开文件选择器");}
        }
        public void fullScreen(boolean enter,Runnable close){
            if(!enter){endVideo();return;}
            if(!resumed||exit!=null){close.run();return;}
            exit=close;
            FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)surface.getLayoutParams();
            params.topMargin=0;surface.setLayoutParams(params);
            for(int i=0;i<frame.getChildCount();i++)if(frame.getChildAt(i)!=surface)frame.getChildAt(i).setVisibility(View.GONE);
            if(Build.VERSION.SDK_INT>=30)getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
        }
        public void download(String url,String mime,String disposition,InputStream content){
            if(!downloads||content==null&&!BrowserRules.web(url)){closeStream(content);note("此下载不可用");return;}
            String filename=URLUtil.guessFileName(url,disposition,mime).replaceAll("[/\\\\]","_");
            new AlertDialog.Builder(SessionScreen.this).setTitle("下载文件").setMessage(filename)
                .setOnCancelListener(d->closeStream(content)).setNegativeButton("取消",(d,i)->closeStream(content))
                .setPositiveButton("保存",(d,i)->{
                    if(!downloads){closeStream(content);return;}
                    if(content!=null) { saveStream(filename,mime,content);return; }
                    DownloadManager.Request req=new DownloadManager.Request(Uri.parse(url)).setTitle(filename)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,filename);
                    getSystemService(DownloadManager.class).enqueue(req);note("已加入下载队列");
                }).show();
        }
        void destroy(){
            clearNotice();detach(surface);
            if(engine!=null){engine.close();engine=null;}
        }
    }
    boolean endVideo(){
        if(exit==null)return false;
        Runnable done=exit;exit=null;
        if(Build.VERSION.SDK_INT>=30)getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
        done.run();if(!isFinishing()&&!isDestroyed()&&!blocked)draw();return true;
    }
    protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=41||picker==null)return;
        ArrayList<Uri> list=new ArrayList<>();
        if(result==RESULT_OK&&data!=null){
            if(data.getClipData()!=null){ClipData clips=data.getClipData();for(int i=0;i<clips.getItemCount();i++)list.add(clips.getItemAt(i).getUri());}
            else list.add(data.getData());
        }
        list.removeIf(u->u==null||!"content".equals(u.getScheme()));
        Consumer<Uri[]> cb=picker;picker=null;cb.accept(list.isEmpty()?null:list.toArray(new Uri[0]));
    }
    static void closeStream(InputStream s){if(s!=null)try{s.close();}catch(IOException ignored){}}
    private void saveStream(String file,String mime,InputStream body){
        ContentResolver resolver=getContentResolver();
        new Thread(()->{
            ContentValues info=new ContentValues();info.put(MediaStore.Downloads.DISPLAY_NAME,file);
            info.put(MediaStore.Downloads.IS_PENDING,1);if(mime!=null)info.put(MediaStore.Downloads.MIME_TYPE,mime);
            Uri destination=null;
            try(InputStream in=body){
                destination=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,info);
                if(destination==null)throw new IOException("无法创建文件");
                try(OutputStream out=resolver.openOutputStream(destination)){
                    if(out==null)throw new IOException("无法写入");
                    byte[] bytes=new byte[32768];for(int n;(n=in.read(bytes))!=-1;)out.write(bytes,0,n);
                }
                info.clear();info.put(MediaStore.Downloads.IS_PENDING,0);resolver.update(destination,info,null,null);
                runOnUiThread(()->note("已保存到下载目录"));
            }catch(IOException|SecurityException e){
                if(destination!=null)resolver.delete(destination,null,null);runOnUiThread(()->note("下载失败："+e.getMessage()));
            }
        },"download").start();
    }
}
