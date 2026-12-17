package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Draw at the actual card size, without bundled bitmaps. */
final class DawnView extends View {
    DawnView(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),s=Math.min(w/370f,h/155f);
        c.translate(w-149*s,h-151*s);
        c.scale(s,s);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xffffdc9d);c.drawCircle(100,43,21,p);
        Path a=new Path();
        a.moveTo(0,153);a.quadTo(66,17,108,93);a.lineTo(154,60);a.lineTo(154,154);a.close();
        p.setColor(0xff89c9ad);c.drawPath(a,p);
        a.reset();a.moveTo(0,144);a.quadTo(75,69,98,91);a.quadTo(135,112,161,95);a.lineTo(160,155);a.lineTo(0,155);a.close();
        p.setColor(0xff53a38f);c.drawPath(a,p);
        a.reset();a.moveTo(0,152);a.quadTo(93,123,154,81);a.lineTo(154,154);a.close();
        p.setColor(0xff337f74);c.drawPath(a,p);
        a.reset();a.moveTo(38,152);a.quadTo(130,121,84,117);a.quadTo(69,112,96,96);a.quadTo(70,108,100,112);a.quadTo(136,121,78,152);a.close();
        p.setColor(0xffe5f4d9);c.drawPath(a,p);
    }
}