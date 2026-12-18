package io.rebrowser;

import android.app.KeyguardManager;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.TextView;
import static android.view.WindowManager.LayoutParams.*;

final class LyricWindow {
    final Context context;
    final WindowManager wm;
    final TextView label;
    final SharedPreferences prefs;
    final WindowManager.LayoutParams layout=new WindowManager.LayoutParams(TYPE_APPLICATION_OVERLAY);
    int mode;
    private float startX,startY;
    private final BroadcastReceiver off=new BroadcastReceiver(){public void onReceive(Context c,Intent i){hide();}};
    LyricWindow(Context c){
        context=c;wm=c.getSystemService(WindowManager.class);prefs=c.getSharedPreferences("lyrics",0);
        label=new TextView(c);label.setTextColor(Color.WHITE);label.setTextSize(18);label.setGravity(Gravity.CENTER);label.setMaxLines(2);label.setShadowLayer(6,0,2,Color.BLACK);
        layout.gravity=Gravity.TOP|Gravity.LEFT;layout.format=PixelFormat.TRANSLUCENT;
        label.setOnTouchListener((v,e)->{
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){startX=e.getRawX()-layout.x;startY=e.getRawY()-layout.y;}
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
                int dx=Math.max(1,width()-layout.width),dy=Math.max(1,height()-layout.height);
                prefs.edit().putFloat("x",clamp((e.getRawX()-startX)/dx)).putFloat("y",clamp((e.getRawY()-startY)/dy)).apply();place();
            }
            return true;
        });
    }
    private float clamp(float v){return Math.max(0,Math.min(1,v));}
    private int width(){return context.getResources().getDisplayMetrics().widthPixels;}
    private int height(){return context.getResources().getDisplayMetrics().heightPixels;}
    private void place(){
        float density=context.getResources().getDisplayMetrics().density;
        layout.width=Math.min(width(),(int)(510*density));layout.height=Math.min(height(),(int)(73*density));
        boolean tablet=context.getResources().getConfiguration().smallestScreenWidthDp>=600;
        layout.x=Math.round((width()-layout.width)*(tablet?prefs.getFloat("x",.5f):.5f));
        layout.y=Math.round((height()-layout.height)*prefs.getFloat("y",.75f));
        layout.flags=FLAG_NOT_FOCUSABLE|FLAG_NOT_TOUCH_MODAL|(mode==2?FLAG_NOT_TOUCHABLE:0);
        layout.alpha=mode==2?.78f:1;
        label.setBackgroundColor(mode==2?Color.TRANSPARENT:0x70181828);
        try{if(label.getParent()==null)wm.addView(label,layout);else wm.updateViewLayout(label,layout);}
        catch(WindowManager.BadTokenException|SecurityException denied){close();}
    }
    void setMode(int value){
        if(value==0){close();return;}
        if(mode==0)context.registerReceiver(off,new IntentFilter(Intent.ACTION_SCREEN_OFF));
        mode=value;
        update(label.getText().toString());
    }
    void update(String line){
        if(mode==0)return;
        if(!Settings.canDrawOverlays(context)){close();return;}
        if(!context.getSystemService(PowerManager.class).isInteractive()||context.getSystemService(KeyguardManager.class).isKeyguardLocked()||line.isEmpty()){hide();return;}
        if(!line.contentEquals(label.getText()))label.setText(line);
        place();
    }
    private void hide(){if(label.getParent()!=null)wm.removeViewImmediate(label);label.setText("");}
    void close(){if(mode!=0){context.unregisterReceiver(off);mode=0;}hide();}
}
