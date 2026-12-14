package dev.riichistyle.manager;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import static dev.riichistyle.manager.ModelCheck.Status.*;

public final class ModelCheckTest {
    private static void verify(int players, Path built, Path custom, Path mortal,
                               ModelCheck.Status... expected) throws Exception {
        Path[] paths={built,custom,mortal};
        byte[][] before=new byte[3][];
        for(int i=0;i<3;i++)if(Files.exists(paths[i]))before[i]=Files.readAllBytes(paths[i]);
        ModelCheck.Result[] results=ModelCheck.run(players,()->Files.newInputStream(built),custom.toFile(),mortal.toFile());
        if(results.length!=3)throw new AssertionError();
        for(int i=0;i<3;i++){
            ModelCheck.Result r=results[i];
            if(r.status!=expected[i] || r.millis<0 || r.failed()!=(expected[i]!=PASS && expected[i]!=ABSENT))
                throw new AssertionError(players+"p slot "+i+": "+r.status+" expected "+expected[i]);
            if(before[i]==null ? Files.exists(paths[i]) : !Arrays.equals(before[i],Files.readAllBytes(paths[i])))
                throw new AssertionError("changed input: "+paths[i]);
        }
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory(Paths.get(args[1]),"selfcheck-");
        Path broken=Files.write(dir.resolve("bad"),new byte[]{1,2,3});
        for(int n:new int[]{3,4}){
            Path built=Paths.get("app/src/main/assets/akagi/akagi"+n+"p.safetensors");
            Path custom=Files.copy(built,dir.resolve("custom-"+n));
            Path missing=dir.resolve("missing-"+n);
            Path mortal=Files.copy(Paths.get(args[0],n==3?"mortal-sanma-bool.onnx":"mortal-bool.onnx"),dir.resolve("mortal-"+n));
            Replay frame=ModelCheck.sample(n);
            try(InputStream in=Files.newInputStream(built)){
                Akagi net=new Akagi(n,in);
                float[] input=net.encode(new Hand(frame),frame);
                if(!Arrays.equals(net.predict(input),PolicyStore.inferSelected(broken.toFile(),false,net,input)))
                    throw new AssertionError("paused Akagi still read the broken copy");
                try{PolicyStore.inferSelected(broken.toFile(),true,net,input);throw new AssertionError();}
                catch(IOException expected){}
                if(!Arrays.equals(net.predict(input),PolicyStore.inferSelected(custom.toFile(),true,net,input)))throw new AssertionError();
            }
            File slot=MortalReview.slot(dir.toFile(),n);
            MortalReview.install(dir.toFile(),Files.newInputStream(mortal),frame);
            byte[] saved=Files.readAllBytes(slot.toPath());
            Path wrong=Paths.get(args[0],n==4?"mortal-sanma-bool.onnx":"mortal-bool.onnx");
            byte[] wrongModel=Files.readAllBytes(wrong);
            try{
                MortalReview.install(dir.toFile(),new ByteArrayInputStream(wrongModel),frame);
                throw new AssertionError("wrong player count accepted");
            }catch(IOException expected){
                String reason=expected.getMessage();
                if(!"Mortal 观察形状、类型或人数不匹配".equals(reason)
                        && !"Mortal mask 形状或类型不匹配".equals(reason))throw expected;
            }
            if(!Arrays.equals(saved,Files.readAllBytes(slot.toPath())))throw new AssertionError("lost previous Mortal slot");
            if(!MortalReview.comparison(dir.toFile(),frame,false).isEmpty() ||
               !MortalReview.comparison(dir.toFile(),frame,true).contains("实验性"))throw new AssertionError();
            if(!Arrays.equals(Files.readAllBytes(mortal),Files.readAllBytes(slot.toPath())))throw new AssertionError();
            verify(n,built,missing,missing,PASS,ABSENT,ABSENT);
            verify(n,built,custom,mortal,PASS,PASS,PASS);
            verify(n,broken,custom,mortal,LOAD,PASS,PASS);
            verify(n,built,broken,mortal,PASS,LOAD,PASS);
            verify(n,built,custom,broken,PASS,PASS,LOAD);
            Path graph=Paths.get(args[1],"akagi"+n+"p.onnx");
            verify(n,built,graph,mortal,PASS,PASS,PASS);
            verify(n,built,Paths.get(args[1],"akagi"+(7-n)+"p.onnx"),mortal,PASS,LOAD,PASS);
            for(float bad:new float[]{Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}){
                float[] scores=new float[n==3?60:82];scores[0]=bad;
                try{ModelCheck.validate(scores,n);throw new AssertionError();}catch(IOException expected){}
            }
            try{ModelCheck.validate(new float[2],n);throw new AssertionError();}catch(IOException expected){}
        }
        System.out.println("ModelCheckTest OK (3p/4p, 14 model combinations, read-only checks, output validation)");
    }
}
