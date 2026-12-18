package io.rebrowser;
import io.rebrowser.reui.R;

import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import static android.view.ViewGroup.LayoutParams.*;

abstract class WebTask extends SessionScreen {
    Page page;
    String current="";
    abstract String startUrl();
    abstract void tools();
    void opened(String url){}
    void message(String url,JSONObject event){}
    boolean desktop(){return tablet()&&landscape();}
    boolean allowUrl(String url){return BrowserRules.web(url)&&url.startsWith("https://");}
    void start(){go(startUrl());}
    void go(String url){page.engine.load(url);}
    void command(String op){if(page!=null)page.engine.send("{\"op\":"+JSONObject.quote(op)+"}");}
    void configure(){page.engine.settings(desktop(),js);}
    void decorate(){floating(R.drawable.i_ellipsis_vertical,"工具",this::tools);}
    void floating(int icon,String title,Runnable fn){
        ImageView v=icon(icon,title,accent,fn);v.setBackground(shape(paper,24));v.setElevation(dp(6));
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(42),dp(42),Gravity.RIGHT|Gravity.CENTER_VERTICAL);p.rightMargin=dp(8);frame.addView(v,p);
    }
    void draw(){
        frame.removeAllViews();bars(false);
        if(!js){
            release();
            TextView disabled=text("此应用需要 JavaScript，请在设备管理中启用。",16,muted);
            disabled.setGravity(Gravity.CENTER);frame.addView(disabled);return;
        }
        if(page==null){
            page=new Page(){
                public void location(String url){if(page==this){current=url;opened(url);}}
                public boolean allow(String url){return allowUrl(url);}
                public void event(String url,String json){
                    if(page!=this||json==null||json.length()>200000||!Sites.trusted(module(),url))return;
                    try{
                        JSONObject event=new JSONObject(json);
                        String type=event.optString("type");
                        if("diagnostic".equals(type)){
                            Diagnostics.history.script(module(),event.optString("code"));
                            return;
                        }
                        if(!module().equals("music")){
                            Diagnostics.Event stage=switch(module()+":"+type){
                                case "mail:body" -> Diagnostics.Event.MAIL_BODY;
                                case "chat:outline" -> Diagnostics.Event.CHAT_OUTLINE;
                                case "chat:manual" -> Diagnostics.Event.CHAT_MANUAL;
                                case "rain:ready" -> Diagnostics.Event.LESSON_READY;
                                case "rain:empty" -> Diagnostics.Event.LESSON_EMPTY;
                                case "rain:tap" -> Diagnostics.Event.LESSON_TAP;
                                case "rain:selection" -> Diagnostics.Event.LESSON_SELECTION;
                                default -> null;
                            };
                            if(stage!=null)Diagnostics.history.add(module(),stage);
                        }
                        message(url,event);
                    }catch(JSONException bad){note("站点数据格式错误");}
                }
            };
            try{page.engine=Backend.factory.open(page,"app-"+module(),false,module());}
            catch(UnsupportedOperationException e){page=null;frame.addView(text(e.getMessage(),16,ink));return;}
            configure();start();
        }
        frame.addView(page.content(),MATCH_PARENT,MATCH_PARENT);decorate();applyPolicy();
    }
    boolean background(){return false;}
    private boolean lastJs=true;
    void applyPolicy(){
        if(lastJs!=js){
            lastJs=js;
            if(!blocked){draw();return;}
        }
        if(page!=null){configure();page.engine.active(resumed||background());}
    }
    void release(){current="";if(page!=null){page.destroy();page=null;}}
    public void onBackPressed(){if(endVideo())return;if(page==null||!page.engine.back())moveTaskToBack(true);}
}
