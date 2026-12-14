package cn.winnerclub.assistant.pilot;
import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;

/** Foreground camera only, decoded locally; no image upload or recording. */
@SuppressWarnings("deprecation") public final class ScanActivity extends LocalActivity implements SurfaceHolder.Callback {
    private Camera camera;private SurfaceView surface;private TextView status;private boolean active,ready,finished;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private final AtomicBoolean decoding=new AtomicBoolean();private long last;
    @Override public void onCreate(Bundle state){super.onCreate(state);LinearLayout body=new LinearLayout(this);body.setOrientation(1);status=new TextView(this);status.setText("对准 Winner 邀请码或配对二维码；只在本机识别，不上传或录制影像。");status.setPadding(20,20,20,20);body.addView(status);surface=new SurfaceView(this);surface.getHolder().addCallback(this);body.addView(surface,new LinearLayout.LayoutParams(-1,0,1));Button close=new Button(this);close.setText("返回，可改用二维码图片或粘贴配对信息");close.setOnClickListener(v->finish());body.addView(close);setContentView(body);if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},61);}
    @Override protected void onResume(){super.onResume();active=true;open();}
    private void open(){if(!active||!ready||camera!=null||finished||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;try{camera=Camera.open();Camera.Parameters p=camera.getParameters();Camera.Size chosen=null;for(Camera.Size s:p.getSupportedPreviewSizes())if(s.width<=1280&&s.height<=720&&(chosen==null||s.width*s.height>chosen.width*chosen.height))chosen=s;if(chosen!=null)p.setPreviewSize(chosen.width,chosen.height);if(p.getSupportedFocusModes()!=null&&p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);camera.setParameters(p);Camera.CameraInfo info=new Camera.CameraInfo();Camera.getCameraInfo(0,info);int rotation=getWindowManager().getDefaultDisplay().getRotation()*90;camera.setDisplayOrientation((info.orientation-rotation+360)%360);camera.setPreviewDisplay(surface.getHolder());camera.setPreviewCallback((bytes,c)->decode(bytes,c.getParameters().getPreviewSize()));camera.startPreview();}catch(Exception e){release();status.setText("相机暂不可用，请返回并选择二维码图片；错误："+e.getClass().getSimpleName());}}
    private void decode(byte[] data,Camera.Size size){long now=android.os.SystemClock.elapsedRealtime();if(!active||finished||now-last<500||!decoding.compareAndSet(false,true))return;last=now;byte[] copy=data.clone();worker.execute(()->{try{String text=QrCodec.preview(copy,size.width,size.height);if(text.startsWith(getIntent().getStringExtra("prefix")==null?"winnerpair://":getIntent().getStringExtra("prefix")))runOnUiThread(()->{if(!finished&&active){finished=true;setResult(RESULT_OK,new Intent().putExtra("qr",text));finish();}});}catch(Exception ignored){}finally{decoding.set(false);}});}
    private void release(){if(camera!=null){camera.setPreviewCallback(null);camera.stopPreview();camera.release();camera=null;}}
    @Override public void surfaceCreated(SurfaceHolder h){ready=true;open();}public void surfaceChanged(SurfaceHolder h,int f,int w,int y){}public void surfaceDestroyed(SurfaceHolder h){ready=false;release();}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==61){if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)open();else status.setText("未授权相机；请返回使用二维码图片或粘贴，不影响其他功能。");}}
    @Override protected void onPause(){active=false;release();super.onPause();}@Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
