package cn.winnerclub.assistant.pilot;

import java.util.concurrent.atomic.AtomicBoolean;

/** One approved run. Only completed answers advance the cursor. */
final class FlowRunner {
    interface Step {
        Object request(int index) throws Exception;
        void accept(String value) throws Exception;
    }
    static String run(int start,int end,AtomicBoolean stop,Step step)throws Exception{
        if(start<0||end>6||start>=end)throw new IllegalArgumentException();
        for(int i=start;i<end;i++){
            if(stop.get())return "已停止后续调用";
            Object value=step.request(i);
            if(stop.get())return "已停止后续调用";
            if(!(value instanceof String)||value.toString().trim().isEmpty()||value.toString().length()>1000)
                return "结果为空或超长，已停止，请单步重试";
            step.accept(value.toString());
        }
        return "已生成全部步骤，请核实";
    }
}
