package cn.winnerclub.assistant.pilot;
import android.graphics.*;
import android.view.View;

final class FlightView extends View {
    float fraction;
    int weather,scene;
    boolean moving,depth;
    private long frame;
    private float travel,altitude,bank;
    boolean cinematic;
    private final Path viewport=new Path();
    private void mist(Canvas c){
        for(int layer=0;layer<2;layer++){
            p.setColor(layer==0?0x22f8ffff:0x43f8ffff);
            for(int i=0;i<5;i++){
                float x=((i*91+420-travel*(layer+1))%420+420)%420-50;
                float y=12+(i*17+layer*11)%21;
                c.drawOval(x-28,y-2,x+22,y+2,p);
                c.drawOval(x-14,y-5,x+9,y+1,p);
            }
        }
    }
    private void light(Canvas c){
        float sun=fraction*270+26;
        int top=night?0xff091830:0xff185188;
        int bottom=night?0xff697ba5:0xffa5e7ed;
        if(fraction>.62f){
            float fade=Math.min(1,(fraction-.62f)*3);
            top=(Integer)new android.animation.ArgbEvaluator().evaluate(fade,top,0xff292554);
            bottom=(Integer)new android.animation.ArgbEvaluator().evaluate(fade,bottom,0xffff9f78);
        }
        p.setShader(new LinearGradient(0,0,0,45,top,bottom,Shader.TileMode.CLAMP));
        c.drawRect(0,0,320,44,p);p.setShader(null);
        float y=32-20*(float)Math.sin(fraction*Math.PI);
        p.setColor(0x20fff0b6);c.drawCircle(sun,y,21,p);
        p.setColor(0x40fff0b6);c.drawCircle(sun,y,13,p);
        p.setColor(0xffffebbf);c.drawCircle(sun,y,8,p);
        if(night){p.setColor(0xff223456);c.drawCircle(sun+3,y-2,7,p);}
        mist(c);
    }
    private final Path face=new Path();
    private void vertex(float x,float y,float z,boolean first){
        float scale=108f/z;
        x=160+x*scale;
        y=37+(altitude-y)*scale;
        if(first)face.moveTo(x,y);else face.lineTo(x,y);
    }
    private void terrain(Canvas c,int color,float left,float right,float near,float far){
        face.rewind();
        vertex(left,0,near,true);vertex(left,0,far,false);
        vertex(right,0,far,false);vertex(right,0,near,false);
        face.close();p.setColor(color);c.drawPath(face,p);
    }
    private void wing(Canvas c,int color,float... xyz){
        face.rewind();
        float cs=(float)Math.cos(bank),sn=(float)Math.sin(bank);
        for(int i=0;i<xyz.length;i+=3){
            float x=xyz[i],y=xyz[i+1],z=xyz[i+2];
            vertex(x*cs-y*sn,altitude-3+y*cs+x*sn+z*.19f,16+z,i==0);
        }
        face.close();p.setColor(color);c.drawPath(face,p);
    }
    private void tower(Canvas c,float x,float z,float w,float h,boolean beacon){
        float far=z+w;
        float side=x>0?x-w:x+w;
        face.rewind();
        vertex(side,0,z,true);vertex(side,0,far,false);
        vertex(side,h,far,false);vertex(side,h,z,false);
        p.setColor(beacon?0xffb1cbda:night?0xff26314c:0xff427494);c.drawPath(face,p);
        face.rewind();vertex(x-w,h,z,true);vertex(x-w,h,far,false);
        vertex(x+w,h,far,false);vertex(x+w,h,z,false);
        p.setColor(beacon?0xffcd5938:night?0xff46618b:0xffb7dfed);c.drawPath(face,p);
        float scale=108/z,center=160+x*scale,top=37+(altitude-h)*scale;
        p.setColor(beacon?0xfff8eee3:night?0xff16223d:0xff638da3);
        c.drawRect(center-w*scale,top,center+w*scale,37+altitude*scale,p);
        if(beacon){
            p.setColor(0xffbd4834);
            c.drawRect(center-w*scale,top+2*scale,center+w*scale,top+3*scale,p);
            p.setColor(0x55fff5b5);c.drawCircle(center,top,scale*2,p);
            p.setColor(0xffffe4a3);c.drawCircle(center,top,scale*.8f,p);
        }else{
            p.setColor(night?0xffffd488:0xffabd1e2);
            for(int i=1;i<h;i+=2)c.drawRect(center-w*scale*.7f,top+i*scale,center+w*scale*.7f,top+(i+.36f)*scale,p);
        }
    }
    private void chase(Canvas c){
        long now=android.os.SystemClock.uptimeMillis();
        boolean animate=moving&&isShown()&&getWindowVisibility()==VISIBLE&&android.animation.ValueAnimator.areAnimatorsEnabled();
        if(animate&&frame!=0)travel=(travel+Math.min(100,now-frame)*.012f)%360;
        frame=animate?now:0;
        float cruise=(float)Math.sin(Math.PI*fraction);
        altitude=5+cruise*14;
        bank=cruise*.23f*(float)Math.sin(travel*Math.PI/30);
        c.save();
        Path mask=viewport;mask.rewind();mask.addRoundRect(0,0,320,108,12,12,Path.Direction.CW);c.clipPath(mask);
        if(cinematic)light(c);
        p.setColor(scene==1?(night?0xff0d3051:0xff087f9d):night?0xff192948:0xff438590);c.drawRect(0,37,320,108,p);
        for(int i=0;scene==0&&i<18;i++){
            int x=i*21;
            face.rewind();face.moveTo(x-35,40);face.lineTo(x,15+(i*17)%21);face.lineTo(x+35,40);
            p.setColor(night?0xff263a5b:0xff79a5b4);c.drawPath(face,p);
            face.rewind();face.moveTo(x,15+(i*17)%21);face.lineTo(x+35,40);face.lineTo(x+8,40);
            p.setColor(night?0xff304368:0xff98bfc4);c.drawPath(face,p);
        }
        if(scene==1){
            p.setColor(0x68bbf6ff);p.setStrokeWidth(.6f);
            for(int i=0;i<70;i++){
                float z=10+(i*13+210-travel%210)%210;
                float x=160+((i*53)%180-90)*108/z,y=37+altitude*108/z;
                c.drawLine(x,y,x+135/z,y,p);
            }
        }
        if(scene!=0){
            for(int n=29;n>=0;n--){
                int i=(n+(int)(travel/12))%30;
                float z=6+n*12-travel%12;
                if(z<8)continue;
                if(scene==1){
                    if(i%4==0)tower(c,i%8==0?14:-14,z,1,7,true);
                }else{
                    tower(c,15,z,2.5f,5+i%5*2,false);
                    tower(c,-17,z,3,6+(i*3)%7,false);
                }
            }
        }
        if(!cinematic||fraction<.16f||fraction>.84f){
        terrain(c,night?0xff13233a:0xff32566b,-7,7,3,240);
        for(int i=19;i>=0;i--){
            float z=5+i*12-travel%12;
            if(z<3)continue;
            terrain(c,0xffcee8ef,-.16f,.16f,z,z+5);
            for(int side:new int[]{-1,1}){
                float edge=side*6.7f;
                terrain(c,0xff87f2e4,edge-.13f,edge+.13f,z,z+8);
                p.setColor(0xffffde90);c.drawCircle(160+edge*108/z,37+altitude*108/z,Math.max(.5f,13/z),p);
                if(scene==0&&i%3==0){
                    terrain(c,night?0xff264664:0xff609e98,side*10,side*36,z,z+9);
                }
            }
        }
        }else{
            for(int i=0;i<22;i++){
                float z=12+(i*29+144-travel%144)%144;
                float x=160+((i*43)%130-65)*108/z,y=37+(altitude-4)*108/z,r=285/z;
                p.setColor(night?0x554a6892:0x66eaffff);
                c.drawOval(x-r*2,y-r*.28f,x+r*2,y+r*.35f,p);
                c.drawOval(x-r,y-r*.5f,x+r,y+r*.15f,p);
            }
        }
        for(int s:new int[]{-1,1}){
            wing(c,0xffb1c7de,0,0,2, s*8,.5f,-2, s*8,.5f,-3,0,0,-1);
            wing(c,0xfff4fdff,0,.1f,2,s*8,.55f,-2,s*2,.2f,0);
            wing(c,0xff61e1d5,s*8,.5f,-2,s*8,1.5f,-2,s*8,.5f,-3);
            wing(c,0xffd6e7ed,0,0,-3,s*3,.25f,-5,0,0,-4);
            wing(c,s<0?0xffabcadb:0xfff1f9ff,0,.8f,1,0,0,6,s*.84f,0,1,0,0,-5);
            wing(c,0xff6b95af,s*.84f,0,1,0,-.7f,0,0,0,-5);
        }
        wing(c,0xff17b9ae,-.15f,.3f,-2,0,2.6f,-4.7f,.15f,0,-5);
        if(weather!=0){
            p.setColor(0x99f0fcff);p.setStrokeWidth(.8f);
            for(int i=0;i<65;i++){
                float x=(i*67+travel)%320,y=(i*31+travel*(weather==1?4.5f:1.5f))%108;
                if(weather==1)c.drawLine(x,y,x-1,y+4,p);else c.drawCircle(x,y,i%2+.6f,p);
            }
        }
        c.restore();
        if(animate)postInvalidateDelayed(50);
    }
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    boolean night,auto;
    FlightView(android.content.Context c,boolean dark){super(c);night=dark;}
    protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight();
        c.save();c.scale(w/320,h/108);
        if(auto){int hour=java.time.LocalTime.now().getHour();night=hour<6||hour>=18;}
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0,0,0,108,night?0xff111d40:scene==2?0xff774a74:0xff265683,night?0xff464274:scene==2?0xffffb879:0xff85cdce,Shader.TileMode.CLAMP));
        c.drawRoundRect(0,0,320,108,12,12,p);p.setShader(null);
        p.setColor(night?0xffdbe9ff:0xffffce86);
        c.drawCircle(251,24,14,p);
        if(night){p.setColor(0xff1f2850);c.drawCircle(256,20,12,p);}
        p.setColor(night?0x99effbff:0x357aceef);
        for(int i=0;i<35;i++)c.drawCircle((i*71)%320,(i*43)%99,i%3+0.6f,p);
        if(depth){chase(c);c.restore();return;}
        for(int i=0;i<8;i++){p.setColor(i%2==0?0x305c91be:0x3073dbcc);
            c.drawOval(48*i-47,92-i%3*9,48*i+88,151,p);}
        for(int i=0;i<7;i++){
            float left=((i*59+fraction*140)%385)-40,y=39+i%3*18;
            p.setColor(night?0x156cbedb:0x44ffffff);
            c.drawOval(left-20,y,left+21,y+7,p);c.drawOval(left-9,y-5,left+12,y+6,p);
        }
        // A miniature terminal, control tower and edge lights below the flight path.
        p.setColor(night?0xff192946:0xff326078);
        c.drawRoundRect(52,84,146,100,3,3,p);c.drawRect(155,69,161,98,p);
        c.drawRoundRect(149,66,167,74,2,2,p);c.drawRect(157,58,159,68,p);
        c.drawRect(8,97,312,105,p);
        p.setColor(night?0xffffd597:0xfface2ea);
        for(int i=0;i<14;i++)c.drawRect(57+i*6,87,61+i*6,92,p);
        c.drawRect(151,68,165,71,p);c.drawCircle(158,58,1.6f,p);
        for(int i=0;i<24;i++)c.drawRect(14+i*12,100,20+i*12,101,p);
        if(weather!=0){
            p.setColor(0x99e5f5ff);p.setStrokeWidth(.75f);
            float phase=moving?(android.os.SystemClock.uptimeMillis()%10000)/10000f:fraction;
            for(int i=0;i<66;i++){
                float x=5+(i*47+310*phase)%310,y=5+(i*23+94*phase*(weather==1?6:2))%94;
                if(weather==1)c.drawLine(x,y,x-2,y+5,p);else c.drawCircle(x,y,.65f+i%3*.35f,p);
            }
            if(moving&&isShown()&&android.animation.ValueAnimator.areAnimatorsEnabled())postInvalidateDelayed(80);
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
