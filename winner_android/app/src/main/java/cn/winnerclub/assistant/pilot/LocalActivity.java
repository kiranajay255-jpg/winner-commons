package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.*;
import android.graphics.Color;

/** Consistent safe areas, font-based sizing and system back across local screens. */
public class LocalActivity extends Activity {
    RoomPanel room;
    CirclePanel circle;
    boolean roomPicking;
    @Override protected void onActivityResult(int code,int result,android.content.Intent intent) {
        super.onActivityResult(code,result,intent);
        if (code==RoomPanel.PICK || code==RoomPanel.SAVE) {
            roomPicking=false;
            if(room!=null)room.fileResult(code,result==RESULT_OK && intent!=null ? intent.getData() : null);
        }
    }
    @Override protected void onStop(){
        if(!roomPicking && room!=null)room.close();
        if(circle!=null)circle.close();
        super.onStop();
    }
    @Override protected void onDestroy(){
        if(room!=null)room.close();
        if(circle!=null)circle.close();
        super.onDestroy();
    }
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().setStatusBarColor(Color.rgb(245,247,249));getWindow().setNavigationBarColor(Color.rgb(245,247,249));getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::onBackPressed);}
    @Override public void setContentView(View view){final int l=view.getPaddingLeft(),t=view.getPaddingTop(),r=view.getPaddingRight(),b=view.getPaddingBottom();view.setOnApplyWindowInsetsListener((v,insets)->{if(Build.VERSION.SDK_INT>=30){android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());v.setPadding(l+safe.left,t+safe.top,r+safe.right,b+safe.bottom);}else v.setPadding(l+insets.getSystemWindowInsetLeft(),t+insets.getSystemWindowInsetTop(),r+insets.getSystemWindowInsetRight(),b+insets.getSystemWindowInsetBottom());return insets;});super.setContentView(view);view.requestApplyInsets();}
}
