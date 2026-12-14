package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Four scalable outline icons; adjacent text provides accessible labels. */
final class NavIcon extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int index;
    NavIcon(Context c,int index,int color){
        super(c);this.index=index;
        pen.setColor(color);pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.8f);pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
    }
    @Override protected void onDraw(Canvas c){
        c.scale(getWidth()/24f,getHeight()/24f);
        switch(index){
            case 0:
                for(int x:new int[]{3,13})for(int y:new int[]{3,13})c.drawRoundRect(x,y,x+7,y+7,2,2,pen);
                break;
            case 1:
                Path chat=new Path();chat.moveTo(4,16);chat.quadTo(2,14,2,11);
                chat.cubicTo(2,0,22,0,22,11);chat.quadTo(22,21,10,19);
                chat.lineTo(4,21);chat.close();c.drawPath(chat,pen);
                c.drawLine(8,9,16,9,pen);c.drawLine(8,13,13,13,pen);break;
            case 2:
                Path folder=new Path();folder.moveTo(3,5);folder.lineTo(10,5);folder.lineTo(12,8);
                folder.lineTo(21,8);folder.lineTo(21,19);folder.lineTo(3,19);folder.close();
                c.drawPath(folder,pen);c.drawLine(4,11,20,11,pen);break;
            default:
                c.drawCircle(12,7,4,pen);c.drawArc(4,14,20,27,180,180,false,pen);
        }
    }
}
