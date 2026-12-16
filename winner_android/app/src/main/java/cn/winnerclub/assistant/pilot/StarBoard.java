package cn.winnerclub.assistant.pilot;

/** A bit represents a lit star. A move toggles its row/column neighbours. */
final class StarBoard {
    static int press(int board,int i){
        int mask=1<<i;
        if(i%3>0)mask|=1<<(i-1);
        if(i%3<2)mask|=1<<(i+1);
        if(i>=3)mask|=1<<(i-3);
        if(i<6)mask|=1<<(i+3);
        return board^mask;
    }
    static int play(int moves){
        int state=0;
        for(int i=0;i<9;i++)if((moves&(1<<i))!=0)state=press(state,i);
        return state;
    }
    static int puzzle(long day){
        return play(1+(int)Math.floorMod(day*71L+41,511L));
    }
    static int solution(int board){
        for(int n=0;n<512;n++)if(play(n)==board)return n;
        throw new IllegalArgumentException();
    }
}
