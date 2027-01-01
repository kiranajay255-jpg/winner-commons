package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.util.concurrent.*;

/** Read only the document picked by the user. Keep annotations, not the original. */
final class Pdf52 {
    static void open(Activity owner,Uri source){new Pdf52(owner).show(source);}
    static void openLinked(Activity owner,Uri source,String digest,int page){
        Pdf52 reader=new Pdf52(owner);
        reader.expected=digest;reader.requested=page;reader.show(source);
    }
    private String expected;
    private int requested;
    final Activity owner;
    final Dialog dialog;
    final TextView status;
    final ImageView image;
    final ScrollView scroll;
    final HorizontalScrollView pan;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    PdfRenderer pdf;
    DraftStore store;
    JSONObject data;
    String id;
    int index,count;
    volatile int revision;
    boolean zoom,ready;
    Pdf52(Activity a){
        owner=a;dialog=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        status=new TextView(a);status.setPadding(28,24,24,12);status.setTextSize(17);status.setText("正在打开 PDF…");
        image=new ImageView(a);scroll=new ScrollView(a);pan=new HorizontalScrollView(a);
        scroll.addView(image);pan.addView(scroll,new FrameLayout.LayoutParams(-2,-1));
    }
    void button(LinearLayout row,String label,Runnable run){
        Button b=new Button(owner);b.setText(label);b.setTextSize(14);b.setMinWidth(0);b.setPadding(0,0,0,0);
        b.setOnClickListener(v->run.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    void show(Uri source){
        LinearLayout root=new LinearLayout(owner),tools=new LinearLayout(owner),bar=new LinearLayout(owner);
        root.setOrientation(1);root.setBackgroundColor(0xffeff5f1);root.addView(status);
        root.addView(pan,new LinearLayout.LayoutParams(-1,0,1));root.addView(tools);root.addView(bar);
        button(bar,"上一页",()->page(index-1));button(bar,"放大/还原",()->{if(ready){zoom=!zoom;page(index);}});
        button(bar,"下一页",()->page(index+1));button(bar,"关闭",dialog::dismiss);
        button(tools,"跳页",()->input(true));button(tools,"书签与笔记",()->input(false));
        button(tools,"书签列表",this::marks);
        if(owner instanceof CampusActivity)button(tools,"本页卡片",()->{
            if(!ready||image.getDrawable()==null)return;
            ((CampusActivity)owner).reply("onPdfPage56",id+":"+index,data.optString("m"+index));
            dialog.dismiss();
        });
        dialog.setContentView(root);
        dialog.setOnDismissListener(d->{revision++;ready=false;image.setImageDrawable(null);
            worker.execute(()->{if(pdf!=null)pdf.close();});worker.shutdown();});
        dialog.show();
        worker.execute(()->{
            File f=null;
            try{
                store=new DraftStore(owner,"reader52");
                f=File.createTempFile("view52",".pdf",owner.getCacheDir());
                java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
                try(InputStream in=owner.getContentResolver().openInputStream(source);FileOutputStream out=new FileOutputStream(f)){
                    byte[] buf=new byte[65536];long total=0;int n;
                    while((n=in.read(buf))>0){total+=n;if(total>64L*1024*1024)throw new IOException();
                        hash.update(buf,0,n);out.write(buf,0,n);}
                }
                id=Queue46.hex(hash.digest());
                if(expected!=null&&!expected.equals(id)){
                    owner.runOnUiThread(()->status.setText("与制卡时的 PDF 不一致。请关闭后选择同一原件。"));return;
                }
                String raw=store.load(id);data=raw.isEmpty()?new JSONObject():new JSONObject(raw);
                ParcelFileDescriptor fd=ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
                try{pdf=new PdfRenderer(fd);}catch(Exception x){fd.close();throw x;}
                count=pdf.getPageCount();if(count<1)throw new IOException();
                owner.runOnUiThread(()->{if(dialog.isShowing()){ready=true;page(Math.max(0,Math.min(count-1,expected==null?data.optInt("page"):requested)));}});
            }catch(Exception ex){owner.runOnUiThread(()->status.setText("无法读取，请选择未加密且不超过 64 MiB 的 PDF。"));}
            finally{if(f!=null)f.delete();}
        });
    }
    void save(){
        try{String snapshot=data.put("page",index).toString();
            worker.execute(()->{try{store.save(id,snapshot);}catch(Exception x){owner.runOnUiThread(()->status.setText("进度或笔记未保存，请检查可用空间"));}});
        }catch(Exception ex){status.setText("无法保存进度");}
    }
    void input(boolean jump){
        if(!ready)return;
        EditText field=new EditText(owner);String k="m"+index;
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1200)});
        if(jump)field.setInputType(2);
        field.setText(jump?String.valueOf(index+1):data.optString(k));
        new AlertDialog.Builder(owner).setTitle(jump?"输入页码":"本页笔记 · 留空只存书签").setView(field)
          .setPositiveButton(jump?"前往":"保存",(d,w)->{
            try{if(jump)page(Integer.parseInt(field.getText().toString())-1);
                else{data.put(k,field.getText().toString());save();label();}}
            catch(Exception e){Toast.makeText(owner,"请核对输入",0).show();}
          }).setNegativeButton("取消",null).setNeutralButton(jump?null:"移除本页标注",(d,w)->{if(!jump){data.remove(k);save();label();}}).show();
    }
    void marks(){
        if(!ready)return;
        java.util.ArrayList<Integer> ids=new java.util.ArrayList<>();
        for(java.util.Iterator<String> it=data.keys();it.hasNext();){String k=it.next();if(k.startsWith("m"))ids.add(Integer.parseInt(k.substring(1)));}
        java.util.Collections.sort(ids);
        String[] labels=new String[ids.size()];
        for(int i=0;i<ids.size();i++)labels[i]="第 "+(ids.get(i)+1)+" 页　"+data.optString("m"+ids.get(i));
        new AlertDialog.Builder(owner).setTitle(ids.isEmpty()?"还没有书签":"我的书签").setItems(labels,(d,i)->page(ids.get(i))).show();
    }
    void label(){status.setText("PDF　"+(index+1)+" / "+count+(data.has("m"+index)?"　★ 已标注":""));}
    void page(int target){
        if(!ready||target<0||target>=count)return;
        int ticket=++revision;
        int desired=Math.max(360,owner.getResources().getDisplayMetrics().widthPixels)*(zoom?2:1);
        worker.execute(()->{
            if(ticket!=revision)return;
            try(PdfRenderer.Page p=pdf.openPage(target)){
                double scale=Math.min((double)desired/p.getWidth(),Math.min(4096.0/p.getHeight(),Math.sqrt(3500000.0/p.getWidth()/p.getHeight())));
                int w=Math.max(1,(int)(p.getWidth()*scale)),h=Math.max(1,(int)(p.getHeight()*scale));
                Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                owner.runOnUiThread(()->{
                    if(ticket!=revision||!dialog.isShowing()){bitmap.recycle();return;}
                    image.setLayoutParams(new FrameLayout.LayoutParams(w,h));image.setImageBitmap(bitmap);
                    scroll.scrollTo(0,0);pan.scrollTo(0,0);index=target;label();save();
                });
            }catch(Exception|OutOfMemoryError x){owner.runOnUiThread(()->status.setText("这一页无法显示，请尝试其他页面"));}
        });
    }
}
