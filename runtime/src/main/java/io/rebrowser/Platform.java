package io.rebrowser;

import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import org.json.*;
import io.rebrowser.reui.R;

final class Platform {
    private Platform() {}
    enum App {
        Mail("mail", "ReOutlook", "收件箱与离线阅读", R.drawable.ic_official_outlook),
        Music("music", "ReMusic", "本地音乐与网易云歌单", R.drawable.i_music_2),
        Chat("chat", "ChatGPT", "对话、附件与提问索引", R.drawable.ic_official_chatgpt),
        Rain("rain", "雨课堂", "课程、讲义与本地笔记", R.drawable.ic_official_rainclass);
        final String id, title, detail;
        final int icon;
        App(String id,String title,String detail,int icon){
            this.id=id;this.title=title;this.detail=detail;this.icon=icon;
        }
        ComponentName launcher(Context c){return new ComponentName(c,"io.rebrowser."+name()+"Launcher");}
        Intent launch(Context c){return new Intent().setClassName(c,"io.rebrowser."+name()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);}
    }
    interface BrowserControl { JSONObject execute(String op,JSONObject request)throws JSONException; }
    static volatile BrowserControl browser;
    static volatile BrowserControl music;
    static Uri uri(Context c){return Uri.parse("content://"+c.getPackageName()+".control");}
    static Bundle policy(Context c,String module){return c.getContentResolver().call(uri(c),"policy",module,null);}
    static Intent admin(Context c){return new Intent().setClassName(c,"io.rebrowser.AdminScreen");}
    static String version(Context c){
        try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}
        catch(android.content.pm.PackageManager.NameNotFoundException impossible){throw new IllegalStateException(impossible);}
    }
}
