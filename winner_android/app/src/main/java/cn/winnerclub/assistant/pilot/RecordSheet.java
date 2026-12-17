package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Read-only detail surface. The page retains its own filtering and write permissions. */
final class RecordSheet extends Dialog {
    interface Reader { void read(int delta); }
    private final Reader reader;
    private final TextView heading;
    private final LinearLayout fields;
    private final ScrollView scroll;
    private final Button prev,next;
    private final int ink,accent;
    private int dp(int n){return Math.round(n*getContext().getResources().getDisplayMetrics().density);}
    private TextView text(String label,int size,int color,boolean bold){
        TextView t=new TextView(getContext());
        t.setText(label);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(4),dp(5),dp(4),dp(5));
        return t;
    }
    private Button control(String title,Runnable action){
        Button b=new Button(getContext(),null,android.R.attr.borderlessButtonStyle);
        b.setText(title);b.setTextSize(15);b.setTextColor(accent);
        b.setMinHeight(dp(48));b.setMinimumWidth(0);b.setMinWidth(0);
        b.setOnClickListener(v->{v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);action.run();});
        return b;
    }
    RecordSheet(Activity host,boolean dark,Reader callback){
        super(host,dark?android.R.style.Theme_Material_Dialog_NoActionBar:android.R.style.Theme_Material_Light_Dialog_NoActionBar);
        reader=callback;ink=dark?0xffedf9f7:0xff122f34;accent=dark?0xff8be5d3:0xff006858;
        Window w=getWindow();w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        w.setBackgroundDrawableResource(android.R.color.transparent);
        LinearLayout root=new LinearLayout(host);root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable panel=new GradientDrawable();panel.setCornerRadius(dp(24));
        panel.setColor(dark?0xff142f32:0xfff3f8f7);root.setBackground(panel);
        root.setPadding(dp(16),dp(16),dp(16),dp(10));
        heading=text("",15,accent,true);heading.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(heading);
        scroll=new ScrollView(host);fields=new LinearLayout(host);fields.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(fields);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout tools=new LinearLayout(host);
        prev=control("上一条",()->reader.read(-1));next=control("下一条",()->reader.read(1));
        for(Button button:new Button[]{prev,control("返回",this::dismiss),next})
            tools.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(tools);setContentView(root);
        GestureDetector gestures=new GestureDetector(host,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onFling(MotionEvent start,MotionEvent end,float vx,float vy){
                if(start==null||Math.abs(vx)<Math.abs(vy)*1.6||Math.abs(start.getX()-end.getX())<dp(60))return false;
                Button target=vx<0?next:prev;
                return target.isEnabled()&&target.performClick();
            }
        });
        scroll.setOnTouchListener((v,event)->{gestures.onTouchEvent(event);return false;});
        resize();
    }
    void resize(){
        Window w=getWindow();
        android.util.DisplayMetrics m=getContext().getResources().getDisplayMetrics();
        w.setLayout(Math.min(dp(600),m.widthPixels-dp(20)),(int)(m.heightPixels*.78));
        w.setGravity(m.widthPixels<dp(650)?Gravity.BOTTOM:Gravity.CENTER);
    }
    void render(JSONObject item) throws JSONException {
        int index=item.getInt("index"),count=item.getInt("count");
        heading.setText(item.getString("kind")+"    "+(index+1)+" / "+count);
        fields.removeAllViews();fields.addView(text(item.getString("title"),24,ink,true));
        JSONArray rows=item.getJSONArray("fields");
        for(int i=0;i<rows.length();i++){
            JSONArray pair=rows.getJSONArray(i);
            fields.addView(text(pair.getString(0),14,accent,true));
            fields.addView(text(pair.getString(1),17,ink,false));
        }
        fields.addView(text("小 Win · 本机提示",14,accent,true));
        fields.addView(text(item.getString("tip"),16,ink,false));
        prev.setEnabled(index>0);next.setEnabled(index+1<count);
        for(Button b:new Button[]{prev,next})b.setAlpha(b.isEnabled()?1f:.4f);
        scroll.scrollTo(0,0);
        if(android.os.Build.VERSION.SDK_INT<26||android.animation.ValueAnimator.areAnimatorsEnabled()){
            fields.setAlpha(.45f);fields.animate().alpha(1).setDuration(150).start();
        }
    }
}
