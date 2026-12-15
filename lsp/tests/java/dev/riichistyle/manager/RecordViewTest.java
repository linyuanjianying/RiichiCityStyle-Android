package dev.riichistyle.manager;
import java.io.*;
public final class RecordViewTest {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    public static void main(String[] args)throws Exception{
        for(int seat=0;seat<2;seat++){
            String path="examples/riichi-city-"+(seat==0?"sanma":"calls")+".jsonl";
            try(InputStream in=new FileInputStream(path)){
                RecordView book=new RecordView(in,seat,args[0]);
                check(book.size()==3+seat,path);
                for(int i=0;i<book.size();i++){
                    String page=book.page(i);check(!page.matches("(?s).*[0-9][mpsz].*"),page);
                    check(page.contains((3+seat)+" 人") && !page.contains("不可用"),page);
                    if(seat==0){
                        check(page.contains("建议切") && page.contains("赤五筒"),page);
                        check(page.contains(new String[]{"摸牌 赤五条","摸牌 北","拔北 1"}[i]),page);
                    }else if(i==0)check(page.contains("鸣牌后无摸牌") && !page.contains("建议切"),page);
                }
            }
        }
        try(InputStream in=new FileInputStream("examples/riichi-city-sanma.jsonl")){
            try{new RecordView(in,3,args[0]);throw new AssertionError();}catch(IOException|IllegalArgumentException expected){}
        }
        System.out.println("RecordViewTest PASS 3+4 frames");
    }
}
