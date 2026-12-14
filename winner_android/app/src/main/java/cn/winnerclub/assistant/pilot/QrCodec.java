package cn.winnerclub.assistant.pilot;
import android.graphics.Bitmap;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.util.*;
/** Shared by camera, imported pictures and actual device checks. */
public final class QrCodec {
    private static String read(LuminanceSource source)throws Exception{Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);return new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(source)),hints).getText();}
    public static String bitmap(Bitmap bitmap)throws Exception{int w=bitmap.getWidth(),h=bitmap.getHeight();if((long)w*h>4000000)throw new Exception("二维码图片过大");int[] pixels=new int[w*h];bitmap.getPixels(pixels,0,w,0,0,w,h);return read(new RGBLuminanceSource(w,h,pixels));}
    public static String preview(byte[] nv21,int width,int height)throws Exception{if(width<=0||height<=0||(long)width*height>2000000||nv21.length<width*height)throw new Exception("相机画面大小无效");return read(new PlanarYUVLuminanceSource(nv21,width,height,0,0,width,height,false));}
}
