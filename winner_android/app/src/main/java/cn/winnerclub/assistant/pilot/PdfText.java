package cn.winnerclub.assistant.pilot;

import android.graphics.pdf.PdfRenderer;
import android.graphics.pdf.content.PdfPageTextContent;
import android.os.ParcelFileDescriptor;
import java.io.*;

/** Loaded only for Android 15+ text-layer PDFs. */
final class PdfText {
    static String read(File file)throws Exception{
        if(file.length()>16777216)throw new IOException("文档超过 16 MiB");
        try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
            PdfRenderer pdf=new PdfRenderer(fd)){
            if(pdf.getPageCount()>100)throw new IOException("PDF 超过 100 页，请拆分");
            StringBuilder text=new StringBuilder();
            for(int i=0;i<pdf.getPageCount();i++){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                try(PdfRenderer.Page page=pdf.openPage(i)){
                    boolean first=true;
                    for(PdfPageTextContent part:page.getTextContents()){
                        String line=part.getText().trim();if(line.isEmpty())continue;
                        if(first){text.append("\n# 第 ").append(i+1).append(" 页\n");first=false;}
                        text.append(line).append('\n');
                        if(text.length()>1048576)throw new IOException("PDF 正文过长，请拆分");
                    }
                }
            }
            return WordText.checked(text.toString());
        }
    }
}
