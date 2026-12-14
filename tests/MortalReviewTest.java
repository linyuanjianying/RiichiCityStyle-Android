package dev.riichistyle.manager;
import java.io.*;
import java.util.*;
import org.json.*;

public class MortalReviewTest {
    static void check(boolean b) { if(!b)throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        File dir=new File(args[1]);
        for(int n:new int[]{3,4}){
            List<Replay> frames=ResponseTest.city(n==3?"sanma":"calls",n==3?0:1,true);
            for(String name:n==3?new String[]{"mortal-sanma-bool"}:new String[]{"mortal-v3-float","mortal-bool"}){
                File f=new File(args[0],name+".onnx");
                for(Replay r:frames){
                    System.out.println(name+" "+r.title+" "+r.hand);
                    JSONArray rows=MortalReview.predict(f,r);
                    check(rows.length()>=1 && rows.length()<=3);
                    String first=rows.getJSONArray(0).getJSONObject(0).getString("type");
                    if(r.response())check(first.equals("Pass"));
                    if(r.afterCall)check(first.equals("Dahai"));
                    if(r.actual().equals("加杠"))check(first.equals("Kakan"));
                    if(r.actual().equals("拔北"))check(first.equals("Kita"));
                }
                Replay first=frames.stream().filter(r->!r.afterCall&&!r.response()).findFirst().get();
                String[] log={""};
                ImportTrace.Sink sink=(event,error)->log[0]=AuditLog.add(log[0],0,"STUDY",event,error);
                try(InputStream in=new FileInputStream(f)){
                    ImportTrace.track(ImportTrace.Engine.MORTAL,n,sink,trace->MortalReview.install(dir,in,first,trace));
                }
                check(log[0].contains("ONNX INFER ") && log[0].contains("ONNX SAVE ") && log[0].contains("ONNX DONE "));
                String report=MortalReview.comparison(dir,first);check(report.contains("实验性"));
                log[0]="";
                try{ImportTrace.track(ImportTrace.Engine.MORTAL,n,sink,
                        trace->MortalReview.install(dir,new ByteArrayInputStream(new byte[]{80,75,3,4,0}),first,trace));throw new AssertionError();}
                catch(IOException ok){}
                check(AuditLog.filter(log[0],"STUDY",true,"IMPORT #").contains("PTH INFER "));
                check(!log[0].contains(" SAVE ") && !log[0].contains(" DONE "));
                check(report.equals(MortalReview.comparison(dir,first)));
                log[0]="";
                File other=new File(args[0],n==3?"mortal-sanma-float.onnx":"mortal-float.onnx");
                try {
                    ImportTrace.track(ImportTrace.Engine.MORTAL,n,sink,trace->MortalReview.install(dir,
                        new FileInputStream(other){
                            public void close() throws IOException {super.close();throw new IOException("provider close");}
                        },first,trace));
                    throw new AssertionError("accepted failed close");
                } catch(IOException expected) {}
                check(AuditLog.filter(log[0],"STUDY",true,"COPY").contains("MS IO"));
                check(!log[0].contains(" SAVE ") && !log[0].contains(" DONE "));
                check(Arrays.equals(java.nio.file.Files.readAllBytes(f.toPath()),
                        java.nio.file.Files.readAllBytes(MortalReview.slot(dir,n).toPath())));
                try(MortalOnnx model=new MortalOnnx(f,n)){
                    JSONObject mismatch=MortalReview.request(first,model.channels,"");
                    mismatch.put("wind",(first.seatWind+1)%n);
                    try{MortalReview.run(mismatch,model);throw new AssertionError();}catch(IOException ok){}
                }
                MortalReview.reset(dir,n);
            }
        }
        String start=ReplayTest.start(false).replaceFirst("'\\?'","'7s'");
        Replay only=ResponseTest.read(start+ReplayTest.draw(0,"6s")+ReplayTest.cut(0,"6s")+ReplayTest.draw(1,"9m")).stream().filter(r->!r.response()).findFirst().get();
        check(!only.prefix().contains("7s") && only.prefix().indexOf("6s")==only.prefix().lastIndexOf("6s"));
        System.out.println("MortalReviewTest OK");
    }
}
