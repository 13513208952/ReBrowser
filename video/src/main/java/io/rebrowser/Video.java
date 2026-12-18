package io.rebrowser;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

public final class Video extends Activity {
    protected void onCreate(Bundle state){
        super.onCreate(state);
        String pkg="com.bilibilitakemeback";
        String digest="f7d7b83ae4ea870bedd6e95c98f65d8271ae5a6e268d779907c073234739750a";
        byte[] hash=new byte[32];for(int i=0;i<32;i++)hash[i]=(byte)Integer.parseInt(digest.substring(2*i,2*i+2),16);
        var pm=getPackageManager();Intent target=pm.getLaunchIntentForPackage(pkg);
        if(target==null){
            Diagnostics.history.add("video",Diagnostics.Event.CLIENT_MISSING);
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/13513208952/BiliClient/releases/latest"))
                .setClassName(this,"io.rebrowser.Browser").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            finishAndRemoveTask();
            return;
        }
        else if(!pm.hasSigningCertificate(pkg,hash,android.content.pm.PackageManager.CERT_INPUT_SHA256)){
            Diagnostics.history.add("video",Diagnostics.Event.SIGNATURE_MISMATCH);
            Toast.makeText(this,"BiliClient 签名与已核对的发行版不符",Toast.LENGTH_LONG).show();finish();return;
        }
        try{
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Diagnostics.history.add("video",Diagnostics.Event.LAUNCHED);
        }catch(android.content.ActivityNotFoundException unavailable){
            Diagnostics.history.add("video",Diagnostics.Event.LAUNCH_FAILED);
            Toast.makeText(this,"客户端入口不可用",Toast.LENGTH_SHORT).show();
        }
        finishAndRemoveTask();
    }
}
