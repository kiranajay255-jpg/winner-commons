package cn.winnerclub.assistant.pilot;
import android.graphics.*;
import android.view.View;

final class FlightView extends View {
    float fraction;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    boolean night,auto;
    FlightView(android.content.Context c,boolean dark){super(c);night=dark;}
    protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();
        c.save();c.scale(w/320,h/108);
        if(auto){int hour=java.time.LocalTime.now().getHour();night=hour<6||hour>=18;}
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0,0,0,108,night?0xff111d40:0xff265683,night?0xff464274:0xff5b96a1,Shader.TileMode.CLAMP));
        c.drawRoundRect(0,0,320,108,12,12,p);p.setShader(null);
        p.setColor(night?0xffdbe9ff:0xffffce86);
        c.drawCircle(251,24,14,p);
        if(night){p.setColor(0xff1f2850);c.drawCircle(256,20,12,p);}
        p.setColor(night?0x99effbff:0x357aceef);
        for(int i=0;i<35;i++)c.drawCircle((i*71)%320,(i*43)%99,i%3+0.6f,p);
        for(int i=0;i<8;i++){p.setColor(i%2==0?0x305c91be:0x3073dbcc);
            c.drawOval(48*i-47,92-i%3*9,48*i+88,151,p);}
        for(int i=0;i<7;i++){
            float left=((i*59+fraction*140)%385)-40,y=39+i%3*18;
            p.setColor(night?0x156cbedb:0x44ffffff);
            c.drawOval(left-20,y,left+21,y+7,p);c.drawOval(left-9,y-5,left+12,y+6,p);
        }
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
