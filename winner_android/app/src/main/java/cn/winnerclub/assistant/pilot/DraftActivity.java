package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.widget.*;
import android.text.Editable;
import android.text.TextWatcher;

/** A personal materials draft, never a business submission. */
public final class DraftActivity extends LocalActivity {
    private DraftStore store;private EditText editor;private TextView state;
    private final Handler handler=new Handler();private final String scope="personal-materials-v1";
    private final Runnable save=()->saveNow();
    @Override public void onCreate(Bundle bundle) {
        super.onCreate(bundle);store=new DraftStore(this);
        LinearLayout body=new LinearLayout(this);body.setPadding(24,32,24,24);body.setOrientation(1);
        state=new TextView(this);state.setTextSize(16);state.setText("个人材料草稿 · 自动保存到本机\n用于想法、活动材料和小Win输入准备，不自动提交到主机；共享手机请用后清除，勿填写密码或保密材料。");body.addView(state);
        editor=new EditText(this);editor.setGravity(48);editor.setHint("写下目标、材料、待确认问题…");editor.setMinLines(8);
        body.addView(editor,new LinearLayout.LayoutParams(-1,0,1));
        try {editor.setText(store.load(scope));}catch(Exception error){state.setText("原草稿无法解密或版本异常，已保留。请勿继续覆盖，先保存诊断。");editor.setEnabled(false);}
        editor.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){handler.removeCallbacks(save);handler.postDelayed(save,500);}public void afterTextChanged(Editable e){}});
        Button copy=new Button(this);copy.setText("复制材料，稍后由本人提交");copy.setOnClickListener(v->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(android.content.ClipData.newPlainText("个人草稿",editor.getText()));state.setText("已复制；剪贴板由系统管理，使用后可清除。没有提交业务操作。");});body.addView(copy);
        Button clear=new Button(this);clear.setText("清除这份草稿");clear.setOnClickListener(v->new AlertDialog.Builder(this).setMessage("清除本机个人草稿？已提交到主机的内容不受影响。")
            .setNegativeButton("保留",null).setPositiveButton("清除",(d,w)->{editor.setEnabled(true);editor.setText("");saveNow();}).show());body.addView(clear);
        setContentView(body);
    }
    private void saveNow(){if(!editor.isEnabled())return;try{store.save(scope,editor.getText().toString());state.setText("已加密保存到本机 · 不自动提交或发积分");}catch(Exception e){state.setText("保存失败，请先复制材料另行保管；未覆盖主机数据。");}}
    @Override protected void onPause(){handler.removeCallbacks(save);saveNow();super.onPause();}
}
