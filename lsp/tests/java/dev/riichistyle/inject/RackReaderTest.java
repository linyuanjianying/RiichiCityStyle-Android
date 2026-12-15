package dev.riichistyle.inject;
import java.util.*;
import dev.riichistyle.manager.TablePolicy;
public class RackReaderTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static TableVision.Image board(String[] faces,int gap){
        int w=1188;int[] rgb=new int[w*540];
        for(int i=0;i<faces.length;i++){
            int x=130+i*50+(i==13?gap:0);
            for(int y=430;y<498;y++)Arrays.fill(rgb,y*w+x,y*w+x+48,0xffffff);
            for(String ref:FaceFeatures.DATA)if(ref.startsWith(faces[i])){
                byte[] p=Base64.getDecoder().decode(ref.substring(2));
                for(int v=0;v<48;v++)for(int u=0;u<36;u++){
                    int j=3*(12*(v/3)+u/3);
                    rgb[(440+v)*w+x+6+u]=(p[j]&255)*65536+(p[j+1]&255)*256+(p[j+2]&255);
                }
            }
        }
        return new TableVision.Image(w,rgb);
    }
    public static void main(String[] args)throws Exception{
        TablePolicy model=new TablePolicy(args[0]);
        for(int n:new int[]{3,4}){
            String[] faces=(n==3?"1m 9m 1p 2p 3p 0p 5p 6s 7s 8s 1z 2z 3z 0s":"1m 2m 3m 0m 5m 6p 7p 8p 1s 2s 3s 4z 7z 5m").split(" ");
            TableVision.Image im=board(faces,12);
            String[] got=RackReader.read(im);
            if(!Arrays.equals(got,faces))throw new AssertionError(Arrays.toString(got));
            TableVision.Result r=RackReader.inspect(im,h->model.choose(n,h));
            check(r.frame!=null && r.frame.x<0 && r.frame.y<0);
            RackReader.Stability s=new RackReader.Stability();
            check(!s.accept(r,100)&&s.accept(r,430)&&!s.accept(r,2000));
            check(RackReader.read(board(faces,0))==null);
            check(RackReader.read(board(Arrays.copyOf(faces,13),12))==null);
            RackReader.Sample rack=RackReader.sample(board(Arrays.copyOf(faces,13),12),h->{throw new AssertionError();});
            RackReader.Sample draw=RackReader.sample(im,h->13);
            check(rack!=null && draw.draw.x==815 && draw.draw.y==463);
            {
                TurnGate g=new TurnGate(new Random(1));g.play=true;
                RackReader.Practice run=new RackReader.Practice();long t=0;
                for(int i=0;i<4;i++)check(run.update(draw,t+=330,g,0,0)==null);
                for(int cycle=0;cycle<2;cycle++){
                    for(int i=0;i<2;i++)check(run.update(rack,t+=330,g,0,0)==null);
                    for(int i=0;i<2;i++)check(run.update(draw,t+=330,g,0,0)==null);
                    check(run.update(draw,t+=330,g,0,0)!=null);
                    for(int i=0;i<4;i++)check(run.update(draw,t+=330,g,0,0)==null);
                }
                check(!run.done);
                check(run.update(draw,run.until,g,0,0)==null && run.done);
            }
            RackReader.Practice bad=new RackReader.Practice();TurnGate g=new TurnGate(new Random());g.play=true;
            bad.expected="different";bad.until=4500;
            bad.update(rack,330,g,0,0);bad.update(rack,660,g,0,0);check(bad.done);
            faces[3]="5z";
            TableVision.Result blank=RackReader.inspect(board(faces,12),h->{throw new AssertionError();});
            check(blank.frame==null && !s.accept(blank,2100) && !s.accept(r,2200));
            Arrays.fill(im.rgb,450*im.w,470*im.w,0);
            check(RackReader.read(im)==null);
        }
        System.out.println("RackReaderTest PASS 3p/4p, missing draw, blank, obstruction, stale frames");
    }
}
