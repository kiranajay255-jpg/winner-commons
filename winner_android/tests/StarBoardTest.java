package cn.winnerclub.assistant.pilot;
import java.util.HashSet;
public class StarBoardTest {
    public static void main(String[] args){
        if(StarBoard.press(0,0)!=11 || StarBoard.press(0,4)!=186)throw new AssertionError();
        HashSet<Integer> seen=new HashSet<>();
        for(int i=0;i<511;i++){
            int board=StarBoard.puzzle(i);
            if(board==0||!seen.add(board))throw new AssertionError("repeated daily puzzle");
            int moves=0;
            while(board!=0&&moves++<9)board=StarBoard.press(board,Integer.numberOfTrailingZeros(StarBoard.solution(board)));
            if(board!=0)throw new AssertionError("hint failed");
        }
        System.out.println("511 unique boards solved");
    }
}
