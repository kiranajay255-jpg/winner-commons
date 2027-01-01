package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.LocalDate;
import java.util.concurrent.Executor;

final class Canvas53 {
    static final int PICK=530;
    private final Activity host;
    private final SharedPreferences prefs;
    private final Runnable refresh, layout, draft, plan;
    private final Executor worker;
    private final String[] base;
    private final File file;
    private final String[] palettes={"松石","远山","琥珀","暮紫"};
    private final int[][] ink={{0xff10483e,0xff24716a},{0xff172e58,0xff386092},{0xff622f25,0xff974720},{0xff372553,0xff765488}};
    private final int[] wash={0xfff2f6f5,0xffeff5ff,0xfffff5e9,0xfff6f1ff};
    private int index=new java.util.Random().nextInt(10000), idea;
    private TextView sentence;
    private boolean active;
    private LocalDate rendered;
    private final Runnable tick=()->next();
    Canvas53(Activity h,Executor ex,String[] words,Runnable show,Runnable edit,Runnable write,Runnable schedule){
        host=h;worker=ex;base=words;refresh=show;layout=edit;draft=write;plan=schedule;
        prefs=h.getSharedPreferences("desk-style",0);
        file=new File(h.getNoBackupFilesDir(),"cover53.jpg");
    }
    private int dp(int n){return Math.round(n*host.getResources().getDisplayMetrics().density);}
    private int palette(){return prefs.getInt("hue53",0);}
    private int speed(){return prefs.getInt("seconds53",0);}
    private boolean enabled(String k){return prefs.getBoolean(k,true);}
    private String[] words(){return Ritual53.lines(prefs.getString("lines53",""),base);}
    private TextView label(String s,int size,boolean bold){
        TextView v=new TextView(host);v.setText(s);v.setTextColor(Color.WHITE);v.setTextSize(size);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(dp(6),0,dp(6),0);v.setMinHeight(dp(48));
        return v;
    }
    void pause(){active=false;stop();}
    void resume(){
        active=true;
        if(rendered!=null&&!rendered.equals(LocalDate.now())){refresh.run();return;}
        play();
    }
    private void stop(){if(sentence!=null)sentence.removeCallbacks(tick);}
    private void play(){
        stop();
        if(active&&sentence!=null&&speed()>0&&words().length>1&&android.animation.ValueAnimator.areAnimatorsEnabled())
            sentence.postDelayed(tick,speed()*1000L);
    }
    private void next(){
        if(sentence==null)return;
        String[] lines=words();index=(index+1)%lines.length;
        sentence.setText(lines[index]);
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            sentence.setAlpha(.65f);sentence.animate().alpha(1).setDuration(300).start();
        }
        play();
    }
    void reset(ScrollView scroll,boolean dark,boolean home){
        stop();sentence=null;rendered=null;
        scroll.setBackgroundColor(dark?0xff0e2325:wash[palette()]);
        if(!home)return;
        rendered=LocalDate.now();
    }
    void add(LinearLayout body){
        if(!enabled("hero53"))return;
        String event=enabled("fest53")?Ritual53.event(rendered):"";

        boolean photo=file.isFile();
        FrameLayout card=new FrameLayout(host);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,ink[palette()]);
        bg.setCornerRadius(dp(22));card.setBackground(bg);card.setClipToOutline(true);
        if(photo){
            ImageView image=new ImageView(host);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(image,new FrameLayout.LayoutParams(-1,-1));
            worker.execute(()->{
                Bitmap b=BitmapFactory.decodeFile(file.getPath());
                if(b!=null)image.post(()->{if(image.isAttachedToWindow())image.setImageBitmap(b);});
            });
        }
        LinearLayout col=new LinearLayout(host);col.setOrientation(1);col.setPadding(dp(12),dp(3),dp(12),dp(5));
        if(photo)col.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xe0142032,0x98081320}));
        LinearLayout row=new LinearLayout(host);
        TextView action=label(event.isEmpty()?"✦  今日探索":"✦  "+event,14,true);
        action.setOnClickListener(v->spark(event));
        row.addView(action,new LinearLayout.LayoutParams(0,-2,1));
        TextView edit=label("外观",14,false);edit.setMinWidth(dp(48));edit.setGravity(Gravity.CENTER);edit.setOnClickListener(v->settings());
        row.addView(edit);col.addView(row);
        if(enabled("quotes53")){
            String[] lines=words();
            sentence=label(lines[index%lines.length],17,false);
            sentence.setLineSpacing(dp(3),1);sentence.setPadding(dp(6),0,dp(6),dp(12));
            sentence.setOnClickListener(v->next());
            sentence.setOnLongClickListener(v->{editWords();return true;});
            col.addView(sentence);play();
        }
        card.addView(col);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);
        body.addView(card,lp);
    }
    private void spark(String event){
        String[] gifts={"给明年今天的自己留下一句约定。","找出三个圆形物件，用最简单的工具估算它们的周长与直径之比。","摘下一句话，写给一位从未读过这本书的人。","把一个大胆的想法变成今天能完成的第一次试验。","记下老师曾说过的一句话，和它改变的一次决定。","留下今年最想重来的一天、最珍贵的一个人和最自豪的一件事。"};
        int k=rendered.getMonthValue()*100+rendered.getDayOfMonth();
        String body=
            event.isEmpty()?Ritual53.spark(rendered,idea):gifts[k==101?0:k==314?1:k==423?2:k==504?3:k==910?4:5];
        AlertDialog.Builder d=new AlertDialog.Builder(host).setTitle(event.isEmpty()?"今日探索":event).setMessage(body)
            .setPositiveButton("记灵感",(x,i)->draft.run()).setNegativeButton("安排时间",(x,i)->plan.run());
        if(event.isEmpty())d.setNeutralButton("换一个",(x,i)->{idea++;spark("");});
        AlertDialog dialog=d.show();
        if(!event.isEmpty()&&android.animation.ValueAnimator.areAnimatorsEnabled()){
            View v=dialog.getWindow().getDecorView();v.setScaleX(.9f);v.setScaleY(.9f);
            v.animate().scaleX(1).scaleY(1).setDuration(460).setInterpolator(new android.view.animation.OvershootInterpolator()).start();
        }
    }
    private void save(String key,int value){prefs.edit().putInt(key,value).apply();refresh.run();}
    private String status(String key){return enabled(key)?"开":"关";}
    void settings(){
        String[] items={"明暗模式  ·  "+(prefs.getBoolean("dark",false)?"深色":"浅色"),
            "工作台配色  ·  "+palettes[palette()],"选择首页壁纸  ·  本机封面","移除壁纸",
            "名言播放  ·  "+(speed()==0?"点按切换":speed()+" 秒"),"编辑我的名言",
            "显示名言  ·  "+status("quotes53"),"节日惊喜  ·  "+status("fest53"),
            "首页封面  ·  "+status("hero53"),"组件排序与显隐"};
        new AlertDialog.Builder(host).setTitle("工作台外观").setItems(items,(d,i)->{
            if(i==1)new AlertDialog.Builder(host).setTitle("工作台配色").setSingleChoiceItems(palettes,palette(),(x,n)->{x.dismiss();save("hue53",n);}).show();
            else if(i==2){
                try{host.startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"),PICK);}
                catch(ActivityNotFoundException e){notice("没有可用的图片选择器");}
            }else if(i==3){
                if(file.exists()&&!file.delete())notice("请稍后再试");else refresh.run();
            }else if(i==4)new AlertDialog.Builder(host).setTitle("仅首页前台播放").setItems(new String[]{"点按切换","每 10 秒","每 30 秒","每分钟"},(x,n)->save("seconds53",new int[]{0,10,30,60}[n])).show();
            else if(i==5)editWords();
            else if(i==9)layout.run();
            else{
                String k=i==0?"dark":i==6?"quotes53":i==7?"fest53":"hero53";
                prefs.edit().putBoolean(k,!prefs.getBoolean(k,i!=0)).apply();refresh.run();
            }
        }).show();
    }
    private void editWords(){
        EditText field=new EditText(host);field.setMinLines(4);field.setMaxLines(8);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1600)});
        field.setHint("每行一句，清空恢复内置名言。请勿填写隐私信息。");field.setText(prefs.getString("lines53",""));
        new AlertDialog.Builder(host).setTitle("我的名言 · 仅本机").setView(field).setNegativeButton("取消",null)
            .setPositiveButton("保存",(d,i)->{index=0;prefs.edit().putString("lines53",field.getText().toString()).putBoolean("quotes53",true).putBoolean("hero53",true).apply();refresh.run();}).show();
    }
    private void notice(String s){Toast.makeText(host,s,Toast.LENGTH_SHORT).show();}
    void photo(android.net.Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())){notice("请从系统相册选择照片");return;}
        worker.execute(()->{
            File tmp=null;
            try{
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                try(java.io.InputStream in=host.getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,o);}
                int size=Math.max(o.outWidth,o.outHeight);
                if(size<=0||size>32768)throw new IOException();
                o.inJustDecodeBounds=false;o.inSampleSize=1;
                while(size/o.inSampleSize>1440)o.inSampleSize*=2;
                Bitmap bmp;
                try(java.io.InputStream in=host.getContentResolver().openInputStream(uri)){bmp=BitmapFactory.decodeStream(in,null,o);}
                if(bmp==null)throw new IOException();
                tmp=File.createTempFile("cover",".jpg",host.getNoBackupFilesDir());
                try(FileOutputStream out=new FileOutputStream(tmp)){
                    if(!bmp.compress(Bitmap.CompressFormat.JPEG,88,out))throw new IOException();
                }
                if(!tmp.renameTo(file))throw new IOException();
                prefs.edit().putBoolean("hero53",true).apply();
                host.runOnUiThread(()->{if(!host.isDestroyed())refresh.run();});
            }catch(IOException|RuntimeException e){host.runOnUiThread(()->notice("图片无法读取，请换一张照片"));}
            finally{if(tmp!=null&&tmp.exists())tmp.delete();}
        });
    }
}
