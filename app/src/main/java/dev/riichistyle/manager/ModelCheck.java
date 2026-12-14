package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.TimeoutException;
import org.json.*;

/** Read-only probes run independently. Never invoke the normal fallback ranking path. */
final class ModelCheck {
    enum Status { PASS, ABSENT, LOAD, RUNTIME, TIMEOUT, MEMORY, OUTPUT }
    interface Asset { InputStream open() throws IOException; }
    private interface Probe { void run() throws Exception; }
    static final class Result {
        final Status status;
        final long millis;
        Result(Status status,long start) {
            this.status=status;
            millis=(System.nanoTime()-start)/1000000L;
        }
        boolean failed(){return status!=Status.PASS && status!=Status.ABSENT;}
    }
    private static final class BadOutput extends IOException {}
    private static Result check(File optional,Probe probe){
        long start=System.nanoTime();
        try {
            if(optional!=null && Files.notExists(optional.toPath()))return new Result(Status.ABSENT,start);
            probe.run();
            return new Result(Status.PASS,start);
        } catch(TimeoutException e){return new Result(Status.TIMEOUT,start);}
          catch(BadOutput e){return new Result(Status.OUTPUT,start);}
          catch(OutOfMemoryError e){return new Result(Status.MEMORY,start);}
          catch(LinkageError e){return new Result(Status.RUNTIME,start);}
          catch(Exception e){return new Result(e.getCause() instanceof LinkageError || "ARM64 FP16 unavailable".equals(e.getMessage())?Status.RUNTIME:Status.LOAD,start);}
    }
    static Replay sample(int n) throws Exception {
        if(n!=3 && n!=4)throw new IllegalArgumentException("players");
        JSONArray scores=new JSONArray(), hands=new JSONArray();
        String[] own="1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E".split(" ");
        for(int i=0;i<n;i++){
            scores.put(n==3?35000:25000);
            JSONArray tiles=new JSONArray();
            for(String t:own)tiles.put(i==0?t:"?");
            hands.put(tiles);
        }
        JSONObject start=new JSONObject().put("type","start_kyoku").put("bakaze","E").put("kyoku",1)
            .put("oya",0).put("honba",0).put("kyotaku",0).put("num_players",n).put("dora_marker","C")
            .put("scores",scores).put("tehais",hands);
        String lines=start+"\n{\"type\":\"tsumo\",\"actor\":0,\"pai\":\"5sr\"}\n";
        return Replay.read(new ByteArrayInputStream(lines.getBytes(StandardCharsets.UTF_8)),0).get(0);
    }
    static void validate(float[] scores,int n) throws BadOutput {
        if(scores==null || scores.length!=(n==3?60:82))throw new BadOutput();
        for(float score:scores)if(!Float.isFinite(score))throw new BadOutput();
    }
    static Result[] run(int n,Asset builtIn,File custom,File mortal) throws Exception {
        Replay r=sample(n);
        float[] features=Akagi.observation(n,new Hand(r),r);
        Result bundled=check(null,()->{
            try(InputStream in=builtIn.open()){validate(new Akagi(n,in).predict(features.clone()),n);}
        });
        Result imported;
        synchronized(PolicyStore.class){
            imported=check(custom,()->validate(PolicyStore.predict(custom,n,features.clone()),n));
        }
        Result experimental;
        synchronized(MortalReview.class){
            experimental=check(mortal,()->{
                JSONArray rows=MortalReview.predict(mortal,r);
                if(rows.length()<1 || rows.length()>3)throw new BadOutput();
                for(int i=0;i<rows.length();i++){
                    JSONArray row=rows.getJSONArray(i);
                    if(row.getJSONObject(0).optString("type").isEmpty() || !Double.isFinite(row.getDouble(1)))throw new BadOutput();
                }
            });
        }
        return new Result[]{bundled,imported,experimental};
    }
}
