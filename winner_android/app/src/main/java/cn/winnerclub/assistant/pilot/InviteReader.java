package cn.winnerclub.assistant.pilot;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.util.*;

final class InviteReader {
    static String read(LuminanceSource source)throws NotFoundException{
        Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);
        BinaryBitmap frame=new BinaryBitmap(new HybridBinarizer(source));
        try{return new MultiFormatReader().decode(frame,hints).getText();}
        catch(NotFoundException missed){
            // A clean, axis-aligned exported symbol may not need finder detection.
            hints.put(DecodeHintType.PURE_BARCODE,Boolean.TRUE);
            return new MultiFormatReader().decode(frame,hints).getText();
        }
    }
}
