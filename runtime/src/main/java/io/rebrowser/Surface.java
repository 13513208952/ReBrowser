package io.rebrowser;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.*;

abstract class Surface extends androidx.activity.ComponentActivity {
    final int white=Color.WHITE;
    int paper, ink, muted, tint, accent, base;
    FrameLayout frame;
    SharedPreferences prefs;
    boolean dark;
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs=getSharedPreferences("ui",MODE_PRIVATE);
        colors();
        frame=new FrameLayout(this);
        frame.setOnApplyWindowInsetsListener((v,insets)->{
            if (Build.VERSION.SDK_INT>=30) {
                var safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets.inset(safe);
            }
            return insets;
        });
        if (Build.VERSION.SDK_INT>=30) getWindow().setDecorFitsSystemWindows(false);
        setContentView(frame);
        bars(false);
    }
    void edgeToEdge() {
        frame.setOnApplyWindowInsetsListener(null);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarContrastEnforced(false);
    }
    void colors() {
        dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        paper=dark?0xff22212b:0xfffefcff; ink=dark?0xffefedf6:0xff22212a;
        muted=dark?0xffb9b6c6:0xff6b6878; accent=dark?0xffc9bbff:0xff5744b5;
        tint=dark?0xff3c3656:0xffefebfa; base=dark?0xff14131c:0xfff2f1f7;
    }
    void bars(boolean photo) {
        frame.setBackgroundColor(photo?0xff21183e:paper);
        if (Build.VERSION.SDK_INT>=30) {
            int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(photo||dark?0:mask,mask);
        } else getWindow().getDecorView().setSystemUiVisibility(photo||dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
    boolean landscape() { return getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE; }
    boolean tablet() { return getResources().getConfiguration().smallestScreenWidthDp>=600; }
    int width() { return getResources().getConfiguration().screenWidthDp; }
    boolean shortScreen() { return getResources().getConfiguration().screenHeightDp<540; }
    LinearLayout box(boolean horizontal) {
        LinearLayout b=new LinearLayout(this); b.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if (horizontal) b.setGravity(Gravity.CENTER_VERTICAL);
        return b;
    }
    GradientDrawable shape(int color,int radius) {
        GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    TextView text(String name,int size,int color) {
        TextView v=new TextView(this); v.setText(name); v.setTextSize(size); v.setTextColor(color); v.setGravity(Gravity.CENTER_VERTICAL); return v;
    }
    void click(View v,Runnable action) {
        v.setOnClickListener(x->action.run()); v.setFocusable(true);
        android.util.TypedValue val=new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground,val,true);
        v.setForeground(getDrawable(val.resourceId));
    }
    ImageView icon(int id,String desc,int color,Runnable action) {
        ImageView v=new ImageView(this);v.setImageResource(id);v.setContentDescription(desc);v.setColorFilter(color);
        v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);if(action!=null)click(v,action);return v;
    }
    TextView pill(String label,Runnable action) {
        TextView b=text(label,14,accent); b.setGravity(Gravity.CENTER); b.setBackground(shape(tint,24));
        b.setPadding(dp(16),dp(11),dp(16),dp(11));click(b,action);return b;
    }
    LinearLayout row(int drawable,String label,String sub,Runnable action) {
        LinearLayout b=box(true);b.setMinimumHeight(dp(52));b.setPadding(dp(12),dp(8),dp(12),dp(8));
        if(drawable!=0)b.addView(icon(drawable,null,accent,null),dp(22),dp(22));
        LinearLayout body=box(false);body.setPadding(dp(12),0,dp(6),0);body.addView(text(label,16,ink));
        if(sub!=null&&!sub.isEmpty()) { TextView detail=text(sub,12,muted);detail.setMaxLines(3);body.addView(detail); }
        b.addView(body,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));if(action!=null)click(b,action);return b;
    }
    void note(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void confirm(String label,String message,Runnable yes){new AlertDialog.Builder(this).setTitle(label).setMessage(message).setNegativeButton("取消",null).setPositiveButton("确认",(d,i)->yes.run()).show();}
    void select(String title,String[] names,Consumer<Integer> action) {
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,i)->action.accept(i)).show();
    }
    void input(String title,String initial,Consumer<String> cb){
        EditText edit=new EditText(this);edit.setSingleLine();edit.setText(initial);edit.selectAll();
        LinearLayout wrap=box(false);wrap.setPadding(dp(20),dp(6),dp(20),0);wrap.addView(edit);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(wrap)
            .setNegativeButton("取消",null).setPositiveButton("确定",(v,i)->cb.accept(edit.getText().toString().trim())).create();
        edit.setOnEditorActionListener((v,i,e)->{d.dismiss();cb.accept(v.getText().toString().trim());return true;});
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);d.show();edit.requestFocus();
    }
    ScrollView scroll(View content){ScrollView scroll=new ScrollView(this);scroll.addView(content,MATCH_PARENT,WRAP_CONTENT);return scroll;}
    void detach(View v) { if(v.getParent() instanceof ViewGroup p)p.removeView(v); }
}
