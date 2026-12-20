package cn.winnerclub.assistant.pilot;

import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.widget.RemoteViews;

/** Shortcuts only. No personal content crosses the launcher boundary. */
public final class DeskWidget extends AppWidgetProvider {
    static Intent open(Context context,int index){
        Intent i=new Intent(context,CampusActivity.class);
        if(index==1)i.putExtra("personalSearch","");
        if(index==2||index==3)i.putExtra("desk",index==2?"sync":"backup");
        return i;
    }
    @Override public void onUpdate(Context context,AppWidgetManager manager,int[] ids){
        RemoteViews views=new RemoteViews(context.getPackageName(),R.layout.desk_widget);
        int[] buttons={R.id.agenda,R.id.assistant,R.id.sync,R.id.history};
        for(int n=0;n<buttons.length;n++){
            Intent intent=open(context,n).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            views.setOnClickPendingIntent(buttons[n],PendingIntent.getActivity(context,3200+n,intent,
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
        }
        for(int id:ids)manager.updateAppWidget(id,views);
    }
}
