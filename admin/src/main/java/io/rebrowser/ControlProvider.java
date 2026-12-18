package io.rebrowser;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.json.*;
import static io.rebrowser.Access.*;
import io.rebrowser.admin.R;
import io.rebrowser.admin.BuildConfig;

public final class ControlProvider extends ContentProvider {
    private static final String OWNER="@owner";
    private final Map<String,String> modules=new LinkedHashMap<>();
    private final Map<String,Long> temporary=new HashMap<>(),requests=new LinkedHashMap<>();
    private String version;
    private final Map<String,String> requestNames=new HashMap<>();
    private final Base64.Decoder decoder=Base64.getUrlDecoder();
    private SharedPreferences state;
    private Access access;
    private String pinned;
    private Authority authority;
    private String binding;
    private boolean deviceAccessLogged;
    private final Set<String> temporaryRequests=new HashSet<>();
    private String lastReader, lastScope;
    private long lastReadAudit;
    public boolean onCreate(){
        Context context=getContext();state=context.getSharedPreferences("control",0);
        String install=state.getString("instance",null);
        if(install==null){install=UUID.randomUUID().toString();state.edit().putString("instance",install).commit();}
        access=new Access(install);
        try(InputStream in=context.getResources().openRawResource(R.raw.admin_root);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[256];for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);pinned=Access.id(out.toByteArray());
            binding=Authority.binding(context.getPackageName(),android.provider.Settings.Secure.getString(
                context.getContentResolver(),android.provider.Settings.Secure.ANDROID_ID));
            authority=new Authority(pinned,binding,new HashSet<>(Arrays.asList(BuildConfig.ADMIN_DEVICES.split(","))));
        }catch(IOException|GeneralSecurityException e){throw new IllegalStateException(e);}
        modules.put("browser","ReBrowser");
        for(Platform.App app:Platform.App.values())modules.put(app.id,app.title);
        version=Platform.version(context);
        return true;
    }
    private static long now(){return SystemClock.elapsedRealtime();}
    private Grant grant(String id){
        return authority.resolve(id,state.getBoolean("deviceDisabled",false),
            state.getString("grant:"+id,null),temporary.getOrDefault(id,0L),now());
    }
    private void audit(String id,String op,String target,String result){
        int n=state.getInt("sequence",0);
        String line=new java.text.SimpleDateFormat("MM-dd HH:mm:ss",Locale.ROOT).format(new Date())+" · "+id.substring(0,Math.min(id.length(),10))+" · "+op+" · "+target+" · "+result;
        state.edit().putString("log:"+(n%200),line).putInt("sequence",n+1).apply();
    }
    private void notifyPolicy(){getContext().getContentResolver().notifyChange(Platform.uri(getContext()),null);}
    private Bundle policy(String id){
        if(!modules.containsKey(id))throw new IllegalArgumentException("模块不可用");
        Bundle b=new Bundle();b.putBoolean("enabled",state.getBoolean("enabled:"+id,true));
        b.putBoolean("javascript",state.getBoolean("javascript:"+id,true));b.putBoolean("downloads",state.getBoolean("downloads:"+id,true));
        b.putInt("limit",state.getInt("limit",3));b.putInt("release",state.getInt("release:"+id,0));return b;
    }
    private JSONObject status(String actor,String target)throws JSONException{
        Grant current=grant(actor);JSONObject result=new JSONObject();
        result.put("version",version).put("engine",Backend.factory.name());
        if(actor.equals(OWNER))result.put("designated",authority.designated()).put("deviceDisabled",state.getBoolean("deviceDisabled",false)).put("root",pinned);
        if(current!=null && current.scope.equals("all")){
            int pid=android.os.Process.myPid();
            Debug.MemoryInfo[] memory=getContext().getSystemService(android.app.ActivityManager.class).getProcessMemoryInfo(new int[]{pid});
            if(memory.length>0)result.put("pid",pid).put("pssKB",memory[0].getTotalPss());
        }
        result.put("role",current==null?"NONE":current.role.name()).put("scope",current==null?"":current.scope);
        if(current!=null&&current.until>0)result.put("seconds",Math.max(0,(current.until-now())/1000));
        JSONArray rows=new JSONArray();
        for(String id:modules.keySet()){
            if(!target.equals("all")&&!target.equals(id))continue;
            if(current!=null&&!current.permits("status",id,now()))continue;
            JSONObject row=new JSONObject().put("id",id).put("name",modules.get(id));
            for(String key:new String[]{"enabled","javascript","downloads"})row.put(key,state.getBoolean(key+":"+id,true));
            rows.put(row);
        }
        return result.put("modules",rows).put("limit",state.getInt("limit",3));
    }
    private JSONObject people()throws JSONException{
        JSONArray roster=new JSONArray(),pending=new JSONArray();
        Set<String> ids=new LinkedHashSet<>(temporary.keySet());
        if(authority.designated())ids.add(pinned);
        for(String k:state.getAll().keySet())if(k.startsWith("grant:"))ids.add(k.substring(6));
        for(String id:ids){Grant g=grant(id);if(g!=null&&!id.equals(OWNER))roster.put(new JSONObject().put("id",id).put("role",g.role.name()).put("scope",g.scope));}
        expire();for(String id:requests.keySet())pending.put(new JSONObject().put("id",id).put("name",requestNames.get(id))
            .put("pinned",authority.isRoot(id)).put("temporary",temporaryRequests.contains(id)));
        return new JSONObject().put("admins",roster).put("requests",pending);
    }
    private void expire(){
        requests.entrySet().removeIf(e->e.getValue()<=now());
        requestNames.keySet().retainAll(requests.keySet());
        temporaryRequests.retainAll(requests.keySet());
        temporary.values().removeIf(t->t<=now());
    }
    private JSONObject approve(String actor,String id,String requested,String scope,boolean owner)throws JSONException{
        expire();
        if(!requests.containsKey(id))throw new SecurityException("申请过期，请重新申请");
        Role role=Role.valueOf(requested);
        authority.checkApproval(id,role,temporaryRequests.contains(id),owner);
        if(!scope.equals("all")&&!modules.containsKey(scope))throw new IllegalArgumentException("无效范围");
        if(role==Role.TEMP)temporary.put(id,now()+TEMP_MS);
        else{
            if(role==Role.ROOT)scope="all";
            if(!state.edit().putString("grant:"+id,role+":"+scope).commit())throw new IllegalStateException("授权保存失败");
            temporary.remove(id);
        }
        requests.remove(id);requestNames.remove(id);temporaryRequests.remove(id);
        audit(actor,"授权 "+role+"/"+scope,id,"完成");return people();
    }
    private JSONObject execute(String actor,JSONObject q,boolean local)throws JSONException{
        String op=q.getString("op"),target=q.optString("target","all");Grant g=grant(actor);
        if(g!=null&&g.role==Role.DEVICE&&!deviceAccessLogged){
            audit(actor,"专属设备根签名","all","通过");deviceAccessLogged=true;
        }
        if(op.equals("request")&&!local){
            if(g!=null)return status(actor,g.scope);
            expire();if(requests.size()>=16&&!requests.containsKey(actor))throw new SecurityException("申请已满");
            boolean session=q.optBoolean("temporary",false);
            if(session)temporaryRequests.add(actor);else temporaryRequests.remove(actor);
            String name=q.optString("name","桌面控制台").replaceAll("[\\p{C}]","");
            requests.put(actor,now()+300000);requestNames.put(actor,name.substring(0,Math.min(40,name.length())));
            audit(actor,session?"申请临时会话":"申请配对","all","待审批");
            return new JSONObject().put("fingerprint",actor).put("pinned",authority.isRoot(actor)).put("temporary",session);
        }
        if(local&&op.equals("owner")){
            temporary.put(OWNER,now()+TEMP_MS);audit(actor,"机主认证","all","15 分钟");return status(actor,"all");
        }
        if(local&&op.equals("end")){temporary.remove(OWNER);audit(actor,"结束临时授权","all","完成");return status(actor,"all");}
        if(local&&op.equals("summary"))return status(actor,"all");
        if(local&&op.equals("inbox"))return people();
        if(local&&op.equals("approve"))return approve(actor,q.getString("id"),q.getString("role"),target,true);
        if(!modules.containsKey(target)&&!target.equals("all"))throw new IllegalArgumentException("未知模块");
        if((op.equals("status")||op.equals("diagnostics"))&&target.equals("all")&&g!=null)target=g.scope;
        if(local&&op.equals("removeLocal"))op="revoke";
        else if(g==null||!g.permits(op,target,now())){audit(actor,"权限不足",target,"拒绝");throw new SecurityException("未授权或超出范围");}
        if(op.equals("player")){
            if(!target.equals("music"))throw new SecurityException("范围必须为 music");
            var player=Platform.music;
            if(player==null)throw new IllegalArgumentException("请先打开 ReMusic");
            JSONObject output=player.execute(op,q);
            audit(actor,op,target,q.getString("action"));return output;
        }
        if(op.equals("workspaces")||op.equals("activate")){
            if(!target.equals("browser"))throw new SecurityException("范围必须为 browser");
            Platform.BrowserControl browser=Platform.browser;
            if(browser==null)throw new IllegalArgumentException("请先打开浏览器");
            JSONObject output=browser.execute(op,q);
            audit(actor,op,target,output.optBoolean("queued")?"已提交":"完成");return output;
        }
        switch(op){
            case "status":return status(actor,target);
            case "diagnostics":{
                if(!actor.equals(lastReader)||!target.equals(lastScope)||now()-lastReadAudit>=60000){
                    audit(actor,"读取诊断",target,"允许");
                    lastReader=actor;lastScope=target;lastReadAudit=now();
                }
                JSONArray rows=new JSONArray();
                for(Diagnostics.Entry e:Diagnostics.history.snapshot(target))
                    rows.put(new JSONArray().put(e.time).put(e.module).put(e.event.name()));
                return new JSONObject().put("scope",target).put("events",rows);
            }
            case "admins":return people();
            case "audit":{
                JSONArray result=new JSONArray();int n=state.getInt("sequence",0);
                for(int i=n-1;i>=Math.max(0,n-200);i--)result.put(state.getString("log:"+(i%200),""));return new JSONObject().put("audit",result);
            }
            case "grant":return approve(actor,q.getString("id"),q.getString("role"),target,false);
            case "revoke":{
                String id=q.getString("id");Grant old=grant(id);
                if(old==null||id.equals(OWNER))throw new IllegalArgumentException("身份不存在");
                if((old.role==Role.DEVICE||old.role==Role.ROOT)&&!local)throw new SecurityException("需机主本机撤销");
                SharedPreferences.Editor edit=state.edit().remove("grant:"+id);
                if(old.role==Role.DEVICE)edit.putBoolean("deviceDisabled",true);
                if(!edit.commit())throw new IllegalStateException("撤销保存失败");
                temporary.remove(id);audit(actor,op,id,"完成");return people();
            }
            case "limit":{
                int value=q.getInt("value");if(!target.equals("browser")||value<1||value>8)throw new IllegalArgumentException("活跃标签页上限 1–8");
                state.edit().putInt("limit",value).apply();break;
            }
            default:{
                if(!modules.containsKey(target))throw new IllegalArgumentException("请选择一个模块");
                SharedPreferences.Editor edit=state.edit();
                switch(op){
                    case "pause","resume" -> edit.putBoolean("enabled:"+target,op.equals("resume"));
                    case "release" -> edit.putInt("release:"+target,state.getInt("release:"+target,0)+1);
                    case "javascript","downloads" -> edit.putBoolean(op+":"+target,q.getBoolean("value"));
                    default -> throw new SecurityException("未知操作");
                }
                edit.apply();
            }
        }
        audit(actor,op,target,q.optString("value","完成"));notifyPolicy();return status(actor,target);
    }
    public synchronized Bundle call(String method,String arg,Bundle extras){
        int uid=Binder.getCallingUid();boolean local=uid==android.os.Process.myUid();
        if(!local&&uid!=2000&&uid!=0)throw new SecurityException("仅限本机或已连接的调试终端");
        long identity=Binder.clearCallingIdentity();
        try{
            if(local&&method.equals("policy"))return policy(arg);
            Bundle response=new Bundle();JSONObject data;
            if(BuildConfig.DEBUG&&method.equals("binding")&&!local){
                data=new JSONObject().put("binding",binding).put("designated",authority.designated()).put("root",pinned);
            }else if(method.equals("challenge"))data=new JSONObject().put("nonce",access.issue(now()));
            else if(method.equals("local")&&local)data=execute(OWNER,new JSONObject(arg),true);
            else if(method.equals("signed")&&arg!=null&&arg.length()<9000){
                String[] parts=arg.split(":",-1);if(parts.length!=4)throw new IllegalArgumentException("格式错误");
                String actor=access.verify(parts[0],parts[1],decoder.decode(parts[2]),decoder.decode(parts[3]),now());
                data=execute(actor,new JSONObject(new String(decoder.decode(parts[1]),StandardCharsets.UTF_8)),false);
            }else throw new SecurityException("签名请求无效");
            response.putString("reply",Base64.getUrlEncoder().withoutPadding().encodeToString(data.toString().getBytes(StandardCharsets.UTF_8)));return response;
        }catch(GeneralSecurityException|JSONException|IllegalArgumentException|SecurityException error){
            Bundle b=new Bundle();b.putString("error",error instanceof GeneralSecurityException?"签名验证失败":error.getMessage());return b;
        }finally{Binder.restoreCallingIdentity(identity);}
    }
    public Cursor query(Uri uri,String[] p,String s,String[] a,String order){throw new UnsupportedOperationException();}
    public String getType(Uri uri){return null;}
    public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    public int delete(Uri uri,String s,String[] args){throw new UnsupportedOperationException();}
    public int update(Uri uri,ContentValues v,String s,String[] args){throw new UnsupportedOperationException();}
}
