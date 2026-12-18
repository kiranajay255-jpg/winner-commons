package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.function.Consumer;

/** Native staging editor. Only the existing page is allowed to submit. */
final class FlowDialog {
    static AlertDialog build(Activity host,JSONObject data,boolean dark,Consumer<JSONObject> submit) throws JSONException {
        Context ctx=new ContextThemeWrapper(host,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);
        int gap=(int)(16*host.getResources().getDisplayMetrics().density);
        ScrollView scroll=new ScrollView(ctx);
        LinearLayout body=new LinearLayout(ctx);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(gap,gap,gap,gap);scroll.addView(body);
        TextView note=new TextView(ctx);note.setText("回填后请核对原表单，再确认提交。密码仅在原表单填写。");body.addView(note);
        Map<String,View> views=new LinkedHashMap<>();
        JSONArray fields=data.getJSONArray("fields");
        for(int i=0;i<fields.length();i++){
            JSONObject field=fields.getJSONObject(i);
            String label=field.getString("label"),kind=field.getString("kind"),value=field.getString("value");
            TextView title=new TextView(ctx);title.setText(label);title.setTextSize(15);
            title.setPadding(0,gap,0,0);body.addView(title);
            View widget;
            if(kind.equals("select-one")){
                Spinner box=new Spinner(ctx);
                JSONArray choices=field.getJSONArray("options");
                ArrayList<String> names=new ArrayList<>(),values=new ArrayList<>();
                for(int k=0;k<choices.length();k++){
                    JSONArray option=choices.getJSONArray(k);
                    if(option.getBoolean(2)&&!option.getString(0).equals(value))continue;
                    values.add(option.getString(0));names.add(option.getString(1));
                }
                if(!values.contains(value)){names.add("未选择");values.add(value);}
                ArrayAdapter<String> adapter=new ArrayAdapter<>(ctx,android.R.layout.simple_spinner_item,names);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                box.setAdapter(adapter);box.setSelection(values.indexOf(value));box.setTag(values);widget=box;
            }else{
                EditText edit=new EditText(ctx);edit.setText(value);edit.setTextSize(17);
                edit.setSingleLine(!kind.equals("textarea"));
                edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
                edit.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
                if(kind.equals("date")){
                    edit.setFocusable(false);edit.setHint("选择日期 · 长按清空");
                    edit.setOnLongClickListener(v->{edit.setText("");return true;});
                    edit.setOnClickListener(v->{
                        java.time.LocalDate now=java.time.LocalDate.now();
                        try{now=java.time.LocalDate.parse(edit.getText());}catch(Exception ignored){}
                        new DatePickerDialog(ctx,(p,y,m,d)->edit.setText(java.time.LocalDate.of(y,m+1,d).toString()),
                            now.getYear(),now.getMonthValue()-1,now.getDayOfMonth()).show();
                    });
                }
                widget=edit;
            }
            widget.setMinimumHeight(gap*3);widget.setId(View.generateViewId());title.setLabelFor(widget.getId());
            widget.setSaveEnabled(false);views.put(field.getString("name"),widget);body.addView(widget,-1,-2);
        }
        AlertDialog dialog=new AlertDialog.Builder(ctx).setTitle(data.getString("title")).setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("回填核对",(d,w)->{
                Map<String,String> values=new LinkedHashMap<>();
                for(String key:views.keySet()){
                    View v=views.get(key);
                    if(v instanceof Spinner){
                        int at=((Spinner)v).getSelectedItemPosition();
                        if(at<0)return;
                        values.put(key,((List<?>)v.getTag()).get(at).toString());
                    }else values.put(key,((EditText)v).getText().toString());
                }
                submit.accept(new JSONObject(values));
            }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setCanceledOnTouchOutside(false);
        return dialog;
    }
}
