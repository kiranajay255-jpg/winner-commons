package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;

public final class LibraryActivity extends LocalActivity {
    private PublicLibrary library;private LinearLayout rows;private EditText search;private TextView status;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();private boolean busy;
    private String category="全部";
    private DraftStore tags;
    private JSONObject marks=new JSONObject();
    private boolean readableMarks;
    private String searched;
    private java.util.Map<String,String> snippets=new java.util.HashMap<>();
    private static final int IMPORT=31,EXPORT=32;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);library=new PublicLibrary(this);
        LinearLayout body=new LinearLayout(this);body.setOrientation(1);body.setPadding(24,32,24,20);
        TextView title=new TextView(this);title.setText("资源中心");title.setTextSize(26);body.addView(title);
        status=new TextView(this);status.setText("只收允许公开分享的资料；来源和许可是人工声明，不自动证明授权。最多100份、总量48MiB，单份16MiB。");body.addView(status);
        search=new EditText(this);search.setSingleLine(true);search.setHint("名称、标签、来源、版本或正文关键词");body.addView(search);
        LinearLayout askBar=new LinearLayout(this);
        Button ask=new Button(this);ask.setAllCaps(false);ask.setText("问小 Win · 查原文");
        ask.setOnClickListener(v->askKnowledge());askBar.addView(ask,new LinearLayout.LayoutParams(0,-2,1));
        Button example=new Button(this);example.setText("试问：草稿");example.setOnClickListener(v->{
            search.setText("草稿");askKnowledge();
        });askBar.addView(example);body.addView(askBar);
        HorizontalScrollView strip=new HorizontalScrollView(this);
        LinearLayout categories=new LinearLayout(this);strip.addView(categories);body.addView(strip);
        for(String name:new String[]{"全部","收藏","文档","表格","PDF","搜正文"}){
            Button option=new Button(this);option.setText(name);option.setTextSize(14);option.setMinWidth(0);option.setMinimumWidth(0);
            option.setOnClickListener(v->{
                if(name.equals("搜正文")){fullText();return;}
                category=name;searched=null;render();
            });categories.addView(option);
        }
        LinearLayout actions=new LinearLayout(this);
        Button add=new Button(this);add.setText("导入资料 / 资源包");add.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("先确认分享范围")
            .setMessage("仅导入你有权保存并公开分享的资料，不导入保密文件、账号名单或私钥。资源包的来源/许可仍需你核验；本操作只保存到本机，不自动发布。")
            .setNegativeButton("返回",null).setPositiveButton("确认并选文件",(d,w)->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");try{startActivityForResult(i,IMPORT);}catch(ActivityNotFoundException e){status.setText("没有可用的系统文件选择器");}}).show());actions.addView(add,new LinearLayout.LayoutParams(0,-2,1));
        Button share=new Button(this);share.setText("另存公开资源包");share.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("将当前资料站全部内容导出为公开资源包。请再次核对来源和许可；已分享副本不能远程撤回。")
            .setNegativeButton("返回",null).setPositiveButton("选择保存位置",(d,w)->{try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"Winner公开资源包.zip"),EXPORT);}catch(ActivityNotFoundException e){status.setText("没有可用的保存程序");}}).show());actions.addView(share,new LinearLayout.LayoutParams(0,-2,1));body.addView(actions);
        ScrollView scroll=new ScrollView(this);rows=new LinearLayout(this);rows.setOrientation(1);scroll.addView(rows);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){searched=null;render();}public void afterTextChanged(Editable e){}});
        tags=new DraftStore(this,"resource-marks-v1");
        try{
            String data=tags.load("private");
            if(!data.isEmpty())marks=new JSONObject(data);
            readableMarks=true;
        }catch(Exception e){status.setText("无法读取个人标签，已保留原数据");}
        setContentView(body);render();
        String term=getIntent().getStringExtra("localTerm");
        if(term!=null&&!term.isEmpty()){search.setText(term);askKnowledge();}
        else if(getIntent().getBooleanExtra("ask",false)){
            title.setText("小 Win · 本机知识库");
            search.setHint("如「草稿」或「来源 许可」");
            status.setText("只查询本机公开资料。用空格连接多个关键词，点击引文核对来源。");
        }
    }
    private String kind(JSONObject row){
        String ext=LocalPolicy.extension(row.optString("name"));
        return ext.equals("pdf")?"PDF":ext.equals("csv")?"表格":"文档";
    }
    private static final class Citation {
        final JSONObject file;
        final Knowledge.Hit hit;
        Citation(JSONObject file,Knowledge.Hit hit){this.file=file;this.hit=hit;}
    }
    private void askKnowledge(){askKnowledge(null,0);}
    private void askKnowledge(java.util.Set<String> scope,int depth){
        String question=search.getText().toString().trim();
        if(question.length()>100){status.setText("请缩短问题");return;}
        String term=Knowledge.normalize(question);
        if(term.length()<2||term.length()>80||term.split(" ").length>8){
            status.setText("请填写 2 至 80 个字符，最多 8 个关键词");return;
        }
        work(()->{
            java.util.ArrayList<Citation> hits=new java.util.ArrayList<>();
            JSONArray files=library.list();int skipped=0;
            for(int i=0;i<files.length();i++){
                if(Thread.currentThread().isInterrupted())return "已停止查询";
                JSONObject file=files.getJSONObject(i);
                if(scope!=null&&!scope.contains(file.getString("path")))continue;
                if(kind(file).equals("PDF")||file.getLong("size")>1048576){skipped++;continue;}
                try(InputStream in=new FileInputStream(library.resolve(file))){
                    byte[] data=PublicLibrary.read(in,1048576);
                    if(!PublicLibrary.digest(data).equals(file.getString("sha256"))){skipped++;continue;}
                    String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
                    Knowledge.Hit hit=Knowledge.best(term,text);
                    if(hit!=null)hits.add(new Citation(file,hit));
                }catch(Exception e){skipped++;}
            }
            hits.sort((a,b)->Integer.compare(b.hit.score,a.hit.score));
            String result="命中 "+hits.size()+" 份 · 跳过 "+skipped+" 份 PDF、大文件或无法校验的资料";
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!question.equals(search.getText().toString().trim()))return;
                LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(32,18,32,18);
                ScrollView scroll=new ScrollView(this);scroll.addView(box);
                TextView intro=new TextView(this);intro.setText(result+"\n"+(hits.isEmpty()?
                    "没有找到可引用的原文。请换关键词，或导入有来源和许可的 UTF-8 文本。":
                    "以下为原文摘录，最多显示 5 份。点击核对文件，版本先后与授权请自行确认。"));
                box.addView(intro);
                java.util.Set<String> sources=new java.util.HashSet<>();
                for(Citation c:hits)sources.add(c.file.optString("path"));
                EditText follow=new EditText(this);follow.setHint("在本轮命中文件中追问");follow.setSingleLine();
                follow.setSaveEnabled(false);
                if(!hits.isEmpty())box.addView(follow);
                AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("第 "+(depth+1)+" 轮 · "+term).setView(scroll)
                    .setNegativeButton("关闭",null);
                if(!hits.isEmpty()){
                    builder.setPositiveButton("继续追问",null);
                    builder.setNeutralButton("摘录简报",(x,w)->brief(term,hits));
                }
                AlertDialog dialog=builder.create();
                for(int i=0;i<Math.min(5,hits.size());i++){
                    Citation c=hits.get(i);JSONObject f=c.file;
                    Button b=new Button(this);b.setAllCaps(false);b.setGravity(android.view.Gravity.START);
                    b.setText("["+ (i+1) +"]  "+c.hit.quote+"\n\n"+f.optString("name")+" · 第 "+c.hit.line+
                        " 行\n版本 "+f.optString("version")+"\n来源 "+f.optString("source")+"\n许可 "+f.optString("rights"));
                    b.setOnClickListener(v->{dialog.dismiss();verifyCitation(f);});box.addView(b);
                }
                dialog.show();
                if(!hits.isEmpty())dialog.getButton(-1).setOnClickListener(v->{
                    String more=follow.getText().toString().trim(),q=Knowledge.normalize(more);
                    if(more.length()>100||q.length()<2||q.length()>80||q.split(" ").length>8){
                        follow.setError("请输入 2 至 80 个字符，最多 8 个关键词");return;
                    }
                    dialog.dismiss();search.setText(more);askKnowledge(sources,depth+1);
                });
            });
            return result;
        });
    }
    private void brief(String term,java.util.List<Citation> hits){
        StringBuilder digest=new StringBuilder();
        java.util.Set<String> seen=new java.util.LinkedHashSet<>();
        for(Citation c:hits){
            if(!seen.add(c.hit.quote))continue;
            digest.append("• ").append(c.hit.quote).append("\n")
                .append(c.file.optString("name")).append(" · ").append(c.file.optString("version"))
                .append(" · 第 ").append(c.hit.line).append(" 行\n\n");
            if(seen.size()==5)break;
        }
        TextView text=new TextView(this);text.setText(digest.toString());text.setTextIsSelectable(true);text.setPadding(32,20,32,20);
        ScrollView page=new ScrollView(this);page.addView(text);
        new AlertDialog.Builder(this).setTitle("摘录简报 · "+term).setView(page).setNegativeButton("关闭",null).show();
    }
    private void verifyCitation(JSONObject cited){
        work(()->{
            JSONArray all=library.list();
            for(int i=0;i<all.length();i++){
                JSONObject now=all.getJSONObject(i);
                if(now.getString("path").equals(cited.getString("path"))&&now.toString().equals(cited.toString())){
                    library.resolve(now);
                    runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())details(now);});
                    return "已核对引用版本";
                }
            }
            return "原引用已撤回或变更，请重新查询";
        });
    }
    private void fullText(){
        String term=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        if(term.isEmpty()){status.setText("输入关键词后再点搜正文");return;}
        work(()->{
            java.util.Map<String,String> found=new java.util.HashMap<>();
            JSONArray items=library.list();int skipped=0;
            for(int i=0;i<items.length();i++){
                JSONObject row=items.getJSONObject(i);
                if(kind(row).equals("PDF") || row.getLong("size")>1024*1024){skipped++;continue;}
                try(InputStream in=new FileInputStream(library.resolve(row))){
                    String text=new String(PublicLibrary.read(in,1024*1024),StandardCharsets.UTF_8);
                    int at=text.toLowerCase(Locale.ROOT).indexOf(term);
                    if(at>=0)found.put(row.getString("path"),text.substring(Math.max(0,Math.min(text.length(),at)-24),
                            Math.min(text.length(),at+70)).replaceAll("\\s+"," "));
                }catch(IOException e){skipped++;}
            }
            runOnUiThread(()->{
                if(term.equals(search.getText().toString().trim().toLowerCase(Locale.ROOT))){
                    searched=term;snippets=found;category="全部";
                }
            });
            return "正文命中 "+found.size()+" 份 · 跳过 "+skipped+" 份 PDF、超过 1 MiB 或无法核验的文件";
        });
    }
    private void render(){
        if(rows==null)return;
        rows.removeAllViews();
        try{
            JSONArray items=library.list();
            String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int visible=0;long used=0;
            TextView heading=new TextView(this);heading.setTextColor(0xff12685e);heading.setPadding(12,16,12,16);rows.addView(heading);
            for(int i=items.length()-1;i>=0;i--){
                JSONObject row=items.getJSONObject(i);used+=row.getLong("size");
                JSONObject mark=marks.optJSONObject(row.getString("path"));
                boolean favorite=mark!=null && mark.optBoolean("favorite");
                if(category.equals("收藏")){if(!favorite)continue;}
                else if(!category.equals("全部") && !kind(row).equals(category))continue;
                String detail=row.getString("name")+"\n"+row.getString("source")+" · v"+row.getString("version");
                if(mark!=null && !mark.optString("tags").isEmpty())detail+="\n# "+mark.optString("tags");
                if(favorite)detail="★ "+detail;
                if(searched!=null){
                    String hit=snippets.get(row.getString("path"));if(hit==null)continue;
                    detail+="\n…"+hit+"…";
                }else if(!detail.toLowerCase(Locale.ROOT).contains(q))continue;
                visible++;
                Button b=new Button(this);b.setAllCaps(false);b.setGravity(android.view.Gravity.START|android.view.Gravity.CENTER_VERTICAL);
                b.setTextColor(0xff164743);b.setText(kind(row)+"   /   "+detail);b.setOnClickListener(v->details(row));rows.addView(b);
            }
            heading.setText((searched==null?category:"正文")+"  ·  "+visible+" 份     本机 "+String.format(Locale.ROOT,"%.2f",used/1048576.0)+" / 48 MiB");
            if(visible==0){TextView empty=new TextView(this);empty.setText("没有匹配资料。可切换分类或导入公开资源包。");rows.addView(empty);}
        }catch(Exception e){status.setText("资料目录无法读取，已保留原内容。请勿删除数据来排查。");}
    }
    private interface Work {String run()throws Exception;}
    private void work(Work work){if(busy){status.setText("正在处理，请稍候");return;}busy=true;status.setText("正在处理本机资料…");worker.execute(()->{String message;try{message=work.run();}catch(Exception e){message=e.getMessage()==null?"操作未完成，原目录已保留":e.getMessage();}final String result=message;runOnUiThread(()->{busy=false;if(!isDestroyed()){status.setText(result);render();}});});}
    private String tagsOf(JSONObject row){
        JSONObject mark=marks.optJSONObject(row.optString("path"));
        return mark==null?"":mark.optString("tags");
    }
    private void related(JSONObject origin){
        try{
            JSONArray items=library.list();
            java.util.List<JSONObject> matches=new java.util.ArrayList<>();
            java.util.Map<String,java.util.List<String>> reasons=new java.util.HashMap<>();
            for(int i=0;i<items.length();i++){
                JSONObject other=items.getJSONObject(i);
                if(origin.getString("path").equals(other.getString("path")))continue;
                java.util.List<String> common=Knowledge.commonTags(tagsOf(origin),tagsOf(other));
                if(common.isEmpty())continue;
                reasons.put(other.getString("path"),common);matches.add(other);
            }
            matches.sort((a,b)->Integer.compare(reasons.get(b.optString("path")).size(),reasons.get(a.optString("path")).size()));
            if(matches.isEmpty()){
                new AlertDialog.Builder(this).setMessage("暂无共同标签。请给至少两份资料保存相同的个人标签。")
                    .setPositiveButton("返回",null).show();return;
            }
            String[] labels=new String[matches.size()];
            for(int i=0;i<labels.length;i++){
                JSONObject file=matches.get(i);
                labels[i]=file.getString("name")+" · "+file.optString("version")+"\n共同标签  "+
                    TextUtils.join(" / ",reasons.get(file.getString("path")));
            }
            new AlertDialog.Builder(this).setTitle("关联资料 · 按共同标签数")
                .setItems(labels,(d,i)->verifyCitation(matches.get(i))).setNegativeButton("返回",null).show();
        }catch(Exception e){status.setText("请刷新本机资料后重试");}
    }
    private void details(JSONObject row){
        try{
            String path=row.getString("path");
            JSONObject current=marks.optJSONObject(path);
            LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(32,12,32,12);
            CheckBox favorite=new CheckBox(this);favorite.setText("收藏此版本");
            favorite.setChecked(current!=null && current.optBoolean("favorite"));box.addView(favorite);
            EditText tagsField=new EditText(this);tagsField.setHint("个人标签，用空格分隔");
            tagsField.setSingleLine(true);tagsField.setSaveEnabled(false);
            tagsField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
            if(current!=null)tagsField.setText(current.optString("tags"));box.addView(tagsField);
            JSONArray items=library.list();
            java.util.List<JSONObject> versions=new java.util.ArrayList<>();
            for(int i=items.length()-1;i>=0;i--){
                JSONObject v=items.getJSONObject(i);
                if(v.optString("name").equals(row.optString("name")))versions.add(v);
            }
            Button history=new Button(this);history.setText("同名版本 · "+versions.size()+" 份");
            history.setOnClickListener(x->{
                String[] titles=new String[versions.size()];
                for(int i=0;i<titles.length;i++){
                    JSONObject v=versions.get(i);
                    titles[i]=v.optString("version")+"  ·  "+v.optLong("size")+" 字节\n"+v.optString("source");
                }
                new AlertDialog.Builder(this).setTitle("已保存版本 · 最近导入在前")
                    .setItems(titles,(d,i)->inspect(versions.get(i))).setNegativeButton("返回",null).show();
            });box.addView(history);
            Button relatedButton=new Button(this);relatedButton.setText("按已保存标签找关联资料");
            relatedButton.setOnClickListener(v->related(row));box.addView(relatedButton);
            Button info=new Button(this);info.setText("来源、许可与移除");info.setOnClickListener(x->inspect(row));box.addView(info);
            new AlertDialog.Builder(this).setTitle(row.optString("name")).setView(box)
                .setPositiveButton("保存标记",(d,w)->{
                    if(!readableMarks){status.setText("标记不可用，请检查本机存储");return;}
                    try{
                        JSONObject next=new JSONObject(marks.toString());
                        String value=tagsField.getText().toString().trim().replaceAll("\\s+"," ");
                        if(!favorite.isChecked() && value.isEmpty())next.remove(path);
                        else next.put(path,new JSONObject().put("favorite",favorite.isChecked()).put("tags",value));
                        tags.save("private",next.toString());marks=next;
                        status.setText("已保存在本机，标记不随公开资源包分享");render();
                    }catch(Exception e){status.setText("保存失败，原标记已保留");}
                }).setNeutralButton("核验并阅读",(d,w)->read(row)).setNegativeButton("返回",null).show();
        }catch(Exception e){status.setText("资源信息无法读取");}
    }
    private void inspect(JSONObject row){try{new AlertDialog.Builder(this).setTitle(row.getString("name")).setMessage("来源："+row.getString("source")+"\n许可："+row.getString("rights")+"\n版本："+row.getString("version")+"\n大小："+row.getLong("size")+" 字节\nSHA-256："+row.getString("sha256"))
        .setNegativeButton("返回",null).setNeutralButton("从本机移除",(d,w)->new AlertDialog.Builder(this).setMessage("移除这份本机资料？不会撤回已导出的副本。")
            .setNegativeButton("保留",null).setPositiveButton("移除",(a,b)->work(()->{library.removeVersion(row.getString("path"));
                if(readableMarks){marks.remove(row.getString("path"));tags.save("private",marks.toString());}
                return "已从本机资料站移除";})).show())
        .setPositiveButton("核验并阅读",(d,w)->read(row)).show();}catch(Exception e){status.setText("条目格式异常");}}
    private void read(JSONObject row){work(()->{File file=library.resolve(row);if(row.getString("name").toLowerCase(Locale.ROOT).endsWith(".pdf")){
            Uri uri=new Uri.Builder().scheme("content").authority(getPackageName()+".files").appendPath("public").appendPath(file.getName()).appendQueryParameter("name",row.getString("name")).build();
            runOnUiThread(()->{try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(ActivityNotFoundException e){status.setText("手机没有PDF阅读器；资料仍已保存，可导出后阅读。");}});return "文件哈希已核验，使用系统PDF阅读器打开";
        }if(file.length()>1024*1024)throw new IOException("纯文本预览限1MiB；资料仍在本机，可另存资源包后用其他阅读器查看");byte[] data;try(InputStream in=new FileInputStream(file)){data=PublicLibrary.read(in,1024*1024);}String text=new String(data,StandardCharsets.UTF_8);
        runOnUiThread(()->{TextView content=new TextView(this);content.setText(text);content.setTextIsSelectable(true);content.setPadding(24,16,24,16);ScrollView scroll=new ScrollView(this);scroll.addView(content);new AlertDialog.Builder(this).setTitle(row.optString("name")).setView(scroll).setPositiveButton("关闭",null).show();});return "已核验并按纯文本显示（不执行HTML/脚本）";});}
    private void extract(Uri uri,String name,String source,String rights,boolean pdf){
        if(pdf&&android.os.Build.VERSION.SDK_INT<35){status.setText("提取 PDF 文字需 Android 15 以上，可直接保存 PDF 原件");return;}
        if(source.isEmpty()||source.length()>450||rights.isEmpty()||rights.length()>500){
            status.setText("请填写来源（最多450字）与公开许可（最多500字）");return;
        }
        work(()->{
            File temp=File.createTempFile("knowledge-",".tmp",getCacheDir());
            try{
                try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(temp)){
                    if(in==null)throw new IOException("无法读取文件");
                    byte[] buffer=new byte[16384];int size=0,n;
                    while((n=in.read(buffer))!=-1){
                        if((size+=n)>16777216)throw new IOException("文档超过 16 MiB");
                        out.write(buffer,0,n);
                    }
                }
                String result=pdf?PdfText.read(temp):WordText.read(temp);
                String target=LocalPolicy.filename(name+".txt");
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    TextView preview=new TextView(this);preview.setText("仅保存以下纯文本。请核对隐藏文字、个人信息及分享授权。导出资源包会包含这份文本。\n\n"+result);
                    preview.setPadding(28,16,28,16);
                    ScrollView scroll=new ScrollView(this);scroll.addView(preview);
                    AlertDialog d=new AlertDialog.Builder(this).setTitle("核对正文 · "+target).setView(scroll)
                        .setNegativeButton("放弃",null).setPositiveButton("保存公开文本",(x,y)->work(()->{
                            library.add(target,result.getBytes(StandardCharsets.UTF_8),source+(pdf?" · PDF 文字层":" · DOCX 正文"),rights);
                            runOnUiThread(()->{category="全部";search.setText("");});return "已处理文本，同一内容不会重复保存";
                        })).create();
                    d.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);d.show();
                });
                return "提取完成，确认后才会入库";
            }finally{temp.delete();}
        });
    }
    private String name(Uri uri){try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())return LocalPolicy.filename(c.getString(0));}catch(Exception ignored){}return "资料.txt";}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();if(!"content".equals(uri.getScheme())){status.setText("仅支持系统文件选择器提供的内容");return;}
        if(request==EXPORT){work(()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){if(out==null)throw new IOException("无法写入保存位置");library.exportPack(out);}return "资源包已保存，请自行决定是否分享；没有自动发送给任何人";});return;}
        if(request!=IMPORT)return;String filename=name(uri);
        if(filename.toLowerCase(Locale.ROOT).endsWith(".zip")){work(()->{File temp=File.createTempFile("public-pack-",".zip",getCacheDir());try{try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(temp)){out.write(PublicLibrary.read(in,LocalPolicy.MAX_PACK+1024*1024));}int added=library.importPack(temp);return "校验通过，新导入 "+added+" 份公开资料；已有相同版本不重复";}finally{temp.delete();}});return;}
        boolean word=filename.toLowerCase(Locale.ROOT).endsWith(".docx"),pdf=filename.toLowerCase(Locale.ROOT).endsWith(".pdf");
        if(!word&&!LocalPolicy.readable(filename)){status.setText("支持 TXT、MD、CSV、DOCX、PDF 和 Winner 资源包");return;}
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(24,12,24,12);EditText source=new EditText(this);source.setHint("作者、出处或整理来源（必填）");form.addView(source);EditText rights=new EditText(this);rights.setHint("允许公开分享的依据或许可（必填）");form.addView(rights);
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(filename).setView(form).setNegativeButton("取消",null);
        if(word||pdf)builder.setNeutralButton("提取正文",(d,w)->extract(uri,filename,source.getText().toString().trim(),rights.getText().toString().trim(),pdf));
        if(!word)builder.setPositiveButton("保存公开资料",(d,w)->{
            String s=source.getText().toString(),r=rights.getText().toString();
            work(()->{byte[] bytes;try(InputStream in=getContentResolver().openInputStream(uri)){bytes=PublicLibrary.read(in,LocalPolicy.MAX_FILE);}
                library.add(filename,bytes,s,r);return "已保存并记录来源与内容校验值";});
        });
        builder.show();
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
