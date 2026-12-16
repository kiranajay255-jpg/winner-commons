package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.widget.*;
import android.view.Gravity;
import android.graphics.drawable.GradientDrawable;
import java.time.LocalDate;
import java.util.ArrayDeque;

final class StarGrid {
    private final Activity a;
    private final Button[] cells=new Button[9];
    private final ArrayDeque<Integer> history=new ArrayDeque<>();
    private final TextView status;
    private final long today=LocalDate.now().toEpochDay();
    private long seed=today;
    private int board=StarBoard.puzzle(seed);
    StarGrid(Activity owner){a=owner;status=new TextView(a);}
    void open(){
        LinearLayout page=new LinearLayout(a);page.setOrientation(1);page.setPadding(24,18,24,18);
        TextView guide=new TextView(a);guide.setText("点一颗星，自己和上下左右一起切换。熄灭所有星星即可过关。");
        page.addView(guide);status.setGravity(Gravity.CENTER);status.setTextSize(17);status.setPadding(0,20,0,20);page.addView(status);
        for(int row=0;row<3;row++){
            LinearLayout strip=new LinearLayout(a);page.addView(strip);
            for(int col=0;col<3;col++){
                final int i=row*3+col;
                Button b=new Button(a);cells[i]=b;b.setTextSize(26);
                b.setOnClickListener(v->{if(board!=0){history.push(board);board=StarBoard.press(board,i);paint();}});
                LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,(int)(64*a.getResources().getDisplayMetrics().density),1);
                p.setMargins(5,5,5,5);strip.addView(b,p);
            }
        }
        LinearLayout tools=new LinearLayout(a);page.addView(tools);
        for(String label:new String[]{"撤销","提示","重来"}){
            Button b=new Button(a);b.setText(label);b.setMinWidth(0);b.setMinimumWidth(0);
            b.setOnClickListener(v->{
                if(label.equals("提示")&&board!=0){
                    int i=Integer.numberOfTrailingZeros(StarBoard.solution(board));
                    status.setText("试试第 "+(i/3+1)+" 行、第 "+(i%3+1)+" 列");return;
                }
                if(label.equals("撤销")&&!history.isEmpty())board=history.pop();
                if(label.equals("重来"))reset();
                paint();
            });
            tools.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        ScrollView scroll=new ScrollView(a);scroll.addView(page);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("星灯阵").setView(scroll)
            .setPositiveButton("换一题",null).setNeutralButton("今日题",null).setNegativeButton("返回",null).show();
        d.getButton(-1).setOnClickListener(v->{seed++;reset();});
        d.getButton(-3).setOnClickListener(v->{seed=today;reset();});paint();
    }
    private void reset(){board=StarBoard.puzzle(seed);history.clear();paint();}
    private void paint(){
        status.setText((board==0?"全部熄灭！":seed==today?"今日题":"练习题")+"  ·  "+history.size()+" 步");
        for(int i=0;i<9;i++){
            boolean on=(board&(1<<i))!=0;
            GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(24);bg.setColor(on?0xfffbd684:0xff193854);
            cells[i].setBackground(bg);cells[i].setTextColor(on?0xff633419:0xff88afc8);
            cells[i].setText(on?"★":"·");
            cells[i].setContentDescription("第"+(i/3+1)+"行第"+(i%3+1)+"列"+(on?"亮":"灭"));
        }
    }
}
