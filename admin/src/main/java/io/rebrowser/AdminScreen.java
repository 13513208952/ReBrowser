package io.rebrowser;

import android.app.*;
import android.content.*;
import android.hardware.biometrics.*;
import android.os.*;
import android.view.*;
import java.util.Base64;
import org.json.*;

public final class AdminScreen extends Surface {
    private CancellationSignal prompt;
    private Runnable legacy;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private AdminUi ui;
    JSONObject call(String op,Object... pairs){
        try{
            JSONObject input=new JSONObject().put("op",op);
            for(int i=0;i<pairs.length;i+=2)input.put((String)pairs[i],pairs[i+1]);
            Bundle data=getContentResolver().call(Platform.uri(this),"local",input.toString(),null);
            if(data.containsKey("error")){note(data.getString("error"));return new JSONObject();}
            return new JSONObject(new String(Base64.getUrlDecoder().decode(data.getString("reply")),java.nio.charset.StandardCharsets.UTF_8));
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    protected void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ui=new AdminUi(this);frame.addView(ui.getView());
    }
    protected void onResume(){super.onResume();draw();}
    protected void onPause(){timer.removeCallbacksAndMessages(null);super.onPause();}
    protected void onDestroy(){if(prompt!=null)prompt.cancel();super.onDestroy();}
    private void authenticate(String reason,Runnable approved){
        if(!getSystemService(KeyguardManager.class).isDeviceSecure()){note("先设置设备锁屏凭据");return;}
        if(Build.VERSION.SDK_INT<30){
            legacy=approved;startActivityForResult(getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent(reason,"ReBrowser"),103);return;
        }
        if(prompt!=null)prompt.cancel();prompt=new CancellationSignal();
        BiometricPrompt auth=new BiometricPrompt.Builder(this).setTitle(reason).setSubtitle("仅用于当前 ReBrowser 安装")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG|BiometricManager.Authenticators.DEVICE_CREDENTIAL).build();
        auth.authenticate(prompt,getMainExecutor(),new BiometricPrompt.AuthenticationCallback(){
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){if(!isDestroyed()&&!isFinishing()){approved.run();draw();}}
            public void onAuthenticationError(int code,CharSequence error){if(!isDestroyed())note(error.toString());}
        });
    }
    protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==103&&legacy!=null){Runnable action=legacy;legacy=null;if(result==RESULT_OK)action.run();}
    }
    void draw(){
        timer.removeCallbacksAndMessages(null);
        JSONObject state=call("summary");ui.render(state);
        int seconds=state.optInt("seconds");
        if(seconds>0)timer.postDelayed(this::draw,Math.min(seconds,60)*1000L+100);
    }
    void owner(boolean active){
        if(active){call("end");draw();}
        else authenticate("授予 15 分钟最高权限",()->call("owner"));
    }
    void revoke(String id){
        confirm("撤销管理员？",id,()->authenticate("确认撤销管理员",()->call("removeLocal","id",id)));
    }
    public void onBackPressed(){if(!ui.back())finish();}
    void approve(String id,boolean pinned,boolean session){
        if(session||pinned){
            String label=session?"授权此终端 15 分钟最高权限":"长期授权预置根密钥";
            confirm(label,id,()->authenticate(label,()->call("approve","id",id,"role",session?"TEMP":"ROOT")));
            return;
        }
        String[] labels={"观察员 · 只读","运维员 · 启停","开发员 · 调试与资源"};
        select("核对公钥指纹\n"+id,labels,index->{
            String role=Access.Role.values()[index].name();
            JSONArray modules=call("summary").optJSONArray("modules");String[] options=new String[modules.length()+1];options[0]="all";
            for(int i=0;i<modules.length();i++)options[i+1]=modules.optJSONObject(i).optString("id");
            select("授权范围",options,n->{Runnable action=()->{call("grant","id",id,"role",role,"target",options[n]);draw();};
                if(call("summary").optInt("seconds")>0)action.run();else authenticate("确认添加下属管理员",()->call("approve","id",id,"role",role,"target",options[n]));
            });
        });
    }
}
