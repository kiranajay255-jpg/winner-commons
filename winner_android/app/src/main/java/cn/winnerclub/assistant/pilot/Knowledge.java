package cn.winnerclub.assistant.pilot;

import java.util.*;

/** Extractive search. Do not synthesize facts or infer policy from a title alone. */
final class Knowledge {
    static final class Hit {
        final int line,score;
        final String quote;
        Hit(int line,int score,String quote){this.line=line;this.score=score;this.quote=quote;}
    }
    static List<String> commonTags(String left,String right){
        Set<String> tags=new LinkedHashSet<>(Arrays.asList(left.toLowerCase(Locale.ROOT).split("[\\s,，、]+")));
        tags.remove("");
        tags.retainAll(Arrays.asList(right.toLowerCase(Locale.ROOT).split("[\\s,，、]+")));
        return new ArrayList<>(tags);
    }
    static String normalize(String question){
        String term=question.toLowerCase(Locale.ROOT).trim()
            .replaceAll("[？?。！!]+$","")
            .replaceFirst("^(请问|帮我查一下|帮我查|如何|怎么|什么是|怎样|关于)","")
            .replaceFirst("(是什么|有哪些|怎么办|如何处理|怎么做|怎么用|在哪里|吗|呢)$","").trim();
        return term.replaceAll("\\s+"," ");
    }
    static Hit best(String term,String text){
        if(term.length()<2 || term.length()>80)return null;
        String[] words=term.split(" ");
        if(words.length>8)return null;
        Hit best=null;
        int line=0;
        for(int start=0;start<text.length();){
            int end=text.indexOf('\n',start);
            if(end<0)end=text.length();
            line++;
            if(end-start>=term.length()&&end-start<=8192){
                String raw=text.substring(start,end).trim();
                if(!raw.startsWith("#")){
                    String lower=raw.toLowerCase(Locale.ROOT);
                    int at=lower.indexOf(term),last=at+term.length();
                    int score=at<0?50:100;
                    if(at<0&&words.length>1){
                        at=lower.length();last=0;
                        for(String word:words){
                            int pos=lower.indexOf(word);
                            if(pos<0){at=-1;break;}
                            at=Math.min(at,pos);last=Math.max(last,pos+word.length());
                        }
                    }
                    if(at>=0&&last-at<=140&&lower.length()==raw.length()){
                        score+=Math.min(20,raw.length()/5);
                        if(best==null||score>best.score){
                            int a=Math.max(0,at-55),b=Math.min(raw.length(),last+100);
                            if(a>0&&Character.isLowSurrogate(raw.charAt(a)))a--;
                            if(b<raw.length()&&Character.isLowSurrogate(raw.charAt(b)))b++;
                            best=new Hit(line,score,(a>0?"…":"")+raw.substring(a,b)+(b<raw.length()?"…":""));
                        }
                    }
                }
            }
            start=end+1;
        }
        return best;
    }
}
