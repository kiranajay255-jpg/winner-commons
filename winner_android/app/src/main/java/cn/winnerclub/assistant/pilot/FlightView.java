package cn.winnerclub.assistant.pilot;
import android.graphics.*;
import android.view.View;

final class FlightView extends View {
    float fraction;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final boolean night;
    FlightView(android.content.Context c,boolean dark){super(c);night=dark;}
    protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();
        c.save();c.scale(w/320,h/108);
        p.setStyle(Paint.Style.FILL);p.setColor(night?0xffdbe9ff:0xffffce86);
        c.drawCircle(251,24,14,p);
        p.setColor(0x406cbedb);
        for(int i=0;i<35;i++)c.drawCircle((i*71)%320,(i*43)%99,i%3+0.6f,p);
        for(int i=0;i<8;i++){p.setColor(i%2==0?0x305c91be:0x3073dbcc);
            c.drawOval(48*i-47,92-i%3*9,48*i+88,151,p);}
        Path curve=new Path();curve.moveTo(18,79);curve.quadTo(160,-39,302,79);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setColor(0x99ffffff);
        p.setPathEffect(new DashPathEffect(new float[]{5,5},0));c.drawPath(curve,p);p.setPathEffect(null);
        PathMeasure m=new PathMeasure(curve,false);Path trail=new Path();float d=m.getLength()*fraction;
        m.getSegment(0,d,trail,true);p.setColor(0xff77f4cc);c.drawPath(trail,p);
        float[] xy=new float[2],t=new float[2];m.getPosTan(d,xy,t);
        p.setStyle(Paint.Style.FILL);c.drawCircle(18,79,4,p);c.drawCircle(302,79,4,p);
        c.translate(xy[0],xy[1]);c.rotate((float)Math.toDegrees(Math.atan2(t[1],t[0])));
        Path plane=new Path();plane.moveTo(15,0);
        float[] pts={4,-3,-4,-15,-7,-15,-4,-3,-11,-2,-15,-6,-16,-6,-14,0,-16,6,-15,6,-11,2,-4,3,-7,15,-4,15,4,3};
        for(int k=0;k<pts.length;k+=2)plane.lineTo(pts[k],pts[k+1]);
        plane.close();p.setColor(Color.WHITE);c.drawPath(plane,p);c.restore();
    }
}
