package dev.riichistyle.manager;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Exercises the same staging, graph validation and CPU inference as the Android file picker. */
public final class PolicyTest {
    public static void main(String[] args) throws Exception {
        try(ai.onnxruntime.OrtSession.RunOptions options=new ai.onnxruntime.OrtSession.RunOptions()){
            ai.onnxruntime.OrtException failure=new ai.onnxruntime.OrtException("simulation");
            PolicyStore.Deadline immediate=new PolicyStore.Deadline(options);
            if(immediate.classify(failure)!=failure)throw new AssertionError();
            immediate.run();if(immediate.disarm())throw new AssertionError();
            PolicyStore.Deadline expired=new PolicyStore.Deadline(options);
            expired.run();Exception result=expired.classify(failure);
            if(!(result instanceof java.util.concurrent.TimeoutException) || result.getCause()!=failure)throw new AssertionError();
        }
        for(int n=3;n<=4;n++){
            Path dir=Paths.get(args[0]);
            byte[] graph=Files.readAllBytes(dir.resolve("akagi"+n+"p.onnx"));
            File slot=dir.resolve(n+".policy").toFile();
            final int players=n;
            String[] history={""};
            ImportTrace.Sink sink=(code,error)->history[0]=AuditLog.add(history[0],0,"STUDY",code,error);
            ImportTrace.track(ImportTrace.Engine.AKAGI,players,sink,
                    trace->PolicyStore.replace(slot,players,new ByteArrayInputStream(graph),trace));
            for(String stage:new String[]{"OPEN","COPY","VALIDATE","INFER","SAVE","DONE"})
                if(!history[0].contains(" "+stage+" "))throw new AssertionError(history[0]);
            JSONObject ref=new JSONObject(new String(Files.readAllBytes(Paths.get("tests/akagi/parity_"+n+"p.json")),"UTF-8"));
            JSONArray raw=ref.getJSONArray("input"), logits=ref.getJSONArray("logits");
            float[] input=new float[raw.length()];
            for(int i=0;i<input.length;i++)input[i]=(float)raw.getDouble(i);
            float[] out=PolicyStore.predict(slot,n,input);
            double error=0;int top=0;
            for(int i=0;i<out.length;i++){
                if(out[i]>out[top])top=i;
                error=Math.max(error,Math.abs(out[i]-logits.getDouble(i)));
            }
            System.out.println(n+"p ONNX top="+top+", max error="+error);
            if(top!=ref.getInt("argmax")||error>=0.001)throw new AssertionError();
            for(byte[] bad:new byte[][]{Arrays.copyOf(graph,100),Files.readAllBytes(dir.resolve("akagi"+(7-n)+"p.onnx"))}){
                history[0]="";
                try{ImportTrace.track(ImportTrace.Engine.AKAGI,players,sink,
                        trace->PolicyStore.replace(slot,players,new ByteArrayInputStream(bad),trace));throw new AssertionError();}
                catch(IOException expected){}
                String failed=AuditLog.filter(history[0],"STUDY",true,"IMPORT #");
                if(!failed.contains("ONNX VALIDATE ") || !failed.contains("MS FORMAT") || history[0].contains(" SAVE ") || history[0].contains(" DONE "))
                    throw new AssertionError(history[0]);
                if(!Arrays.equals(graph,Files.readAllBytes(slot.toPath())))throw new AssertionError("lost previous selection");
            }
            try(InputStream in=Files.newInputStream(Paths.get("app/src/main/assets/akagi/akagi"+n+"p.safetensors"))){PolicyStore.replace(slot,n,in);}
            byte[] old=Files.readAllBytes(slot.toPath());
            history[0]="";
            try {
                ImportTrace.track(ImportTrace.Engine.AKAGI,players,sink,trace->PolicyStore.replace(slot,players,
                    new ByteArrayInputStream(graph) {
                        public void close() throws IOException { throw new IOException("provider close"); }
                    },trace));
                throw new AssertionError("accepted failed close");
            } catch (IOException expected) {}
            if(!Arrays.equals(old,Files.readAllBytes(slot.toPath())) || history[0].contains(" SAVE ") ||
                !AuditLog.filter(history[0],"STUDY",true,"COPY").contains("MS IO"))throw new AssertionError(history[0]);
            float[] nativeOutput=PolicyStore.predict(slot,n,input);
            for(int i=0;i<out.length;i++)if(Math.abs(out[i]-nativeOutput[i])>=0.001)throw new AssertionError();
        }
        System.out.println("PolicyTest OK");
    }
}
