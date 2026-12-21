package cn.winnerclub.assistant.pilot;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.widget.RemoteViews;
import org.json.*;
import java.time.LocalDate;

/** Shortcuts only. No personal content crosses the launcher boundary. */
public final class DeskWidget extends AppWidgetProvider {
    static Intent open(Context context,int index){
        Intent i=new Intent(context,CampusActivity.class);
        if(index==1)i.putExtra("personalSearch","");
        if(index==2||index==3)i.putExtra("desk",index==2?"sync":"backup");
        return i;
    }
    static void refresh(Context c){
        Context app=c.getApplicationContext();
        AppWidgetManager m=AppWidgetManager.getInstance(app);
        int[] ids=m.getAppWidgetIds(new ComponentName(app,DeskWidget.class));
        if(ids.length>0)new DeskWidget().onUpdate(app,m,ids);
    }
    static String brief(Context c){
        LocalDate now=LocalDate.now();
        String day=now.toString(),prefix=now.getMonthValue()+"月"+now.getDayOfMonth()+"日";
        try{
            String raw=new DraftStore(c,"personal-plan-v1").load("list");
            JSONArray plans=new JSONArray(raw.isEmpty()?"[]":raw);
            int today=0,late=0,inbox=0;
            for(int i=0;i<plans.length();i++){
                JSONObject p=plans.getJSONObject(i);
                if(p.optBoolean("done"))continue;
                String due=p.optString("due");
                if(day.equals(due))today++;else if(!due.isEmpty()&&due.compareTo(day)<0)late++;
            }
            synchronized(WorkspaceArchive.class){
                DraftStore queue=WorkspaceJob.inbox(c);
                for(int n=0;n<3;n++)if(!queue.load(WorkspaceJob.slot(n)).isEmpty())inbox++;
            }
            return prefix+"   今天 "+today+" · 逾期 "+late+" · 待合并 "+inbox;
        }catch(Exception e){return prefix+"   解锁后查看";}
    }
    @Override public void onUpdate(Context context,AppWidgetManager manager,int[] ids){
        RemoteViews views=new RemoteViews(context.getPackageName(),R.layout.desk_widget);
        views.setTextViewText(R.id.pulse,context.getSharedPreferences("desk-style",0).getBoolean("counts",false)
            ?brief(context):java.time.LocalDate.now()+"   ·   Winner");
        int[] buttons={R.id.agenda,R.id.assistant,R.id.sync,R.id.history};
        for(int n=0;n<buttons.length;n++){
            Intent intent=open(context,n).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            views.setOnClickPendingIntent(buttons[n],PendingIntent.getActivity(context,3200+n,intent,
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
        }
        for(int id:ids)manager.updateAppWidget(id,views);
    }
}
