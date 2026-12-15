package dev.riichistyle.inject;
import java.util.Arrays;
public final class VisibleRackTest {
    private static int checks;
    static void check(boolean ok){checks++;if(!ok)throw new AssertionError("VisibleRack check "+checks);}
    static boolean rejected(String faces,int players){return VisibleRack.fromFaces(faces.split(" "),players).faces==null;}
    // Synthetic image fixtures only. No user screenshots are packaged.
    private static void visibleDetails(){
        String[] f="1m 9m 1p 2p 3p 0p 5p 6s 7s 8s 1z 2z 3z 0s".split(" ");
        for(int index:new int[]{0,6,11,13}){
            TableVision.Image im=RackReaderTest.board(f,12);
            int x=130+index*50+(index==13?12:0);
            for(int y=430;y<498;y++)Arrays.fill(im.rgb,y*im.w+x,y*im.w+x+48,y<436?0xbabac2:0xe9e9e9);
            check("5z".equals(VisibleRack.inspect(im,3).faces[index]));
            check(VisibleRack.inspect(im,3).faces[index].equals(RackReader.read(im)[index]));
            for(int y=452;y<473;y++)Arrays.fill(im.rgb,y*im.w+x+7,y*im.w+x+39,0xffffff);
            check("?".equals(VisibleRack.inspect(im,3).faces[index]));
            for(int y=439;y<495;y++)Arrays.fill(im.rgb,y*im.w+x+3,y*im.w+x+45,0xe9e9e9);
            for(int start:new int[]{442,470})for(int j=0;j<24;j++){
                int half=(j<4 || j>=20 || (j>=10 && j<14))?6:3;
                Arrays.fill(im.rgb,(start+j)*im.w+x+24-half,(start+j)*im.w+x+24+half,0x387852);
            }
            check("2s".equals(VisibleRack.inspect(im,3).faces[index]));
            check(VisibleRack.inspect(im,3).faces[index].equals(RackReader.read(im)[index]));
            for(int y=442;y<466;y++)Arrays.fill(im.rgb,y*im.w+x+18,y*im.w+x+30,0xe9e9e9);
            check("?".equals(VisibleRack.inspect(im,3).faces[index]));
            for(int y=442;y<494;y++)Arrays.fill(im.rgb,y*im.w+x+19,y*im.w+x+29,0x387852);
            check("?".equals(VisibleRack.inspect(im,3).faces[index]));
        }
        TableVision.Image src=RackReaderTest.board(f,12);
        TableVision.Image dst=new TableVision.Image(src.w,new int[src.rgb.length]);
        for(int i=0;i<14;i++)for(int y=430;y<498;y++){
            int p=y*src.w+130+i*50+(i==13?12:0);
            System.arraycopy(src.rgb,p,dst.rgb,p+i/2,48);
        }
        check(Arrays.equals(VisibleRack.inspect(dst,3).faces,f));
    }
    public static void main(String[] args){
        visibleDetails();
        for(int n:new int[]{3,4}){
            String[] f=(n==3?"1m 9m 1p 2p 3p 0p 5p 6s 7s 8s 1z 2z 3z 0s":"1m 2m 3m 0m 5m 6p 7p 8p 1s 2s 3s 4z 7z 5m").split(" ");
            String[] held=Arrays.copyOf(f,13);
            VisibleRack wait=VisibleRack.inspect(RackReaderTest.board(held,0),n);
            VisibleRack draw=VisibleRack.inspect(RackReaderTest.board(f,12),n);
            check(Arrays.equals(wait.faces,held));check(Arrays.equals(draw.faces,f));
            check(!wait.label.contains("摸牌") && draw.label.endsWith("摸牌 · "+(n==3?"赤五条":"五万")));
            check(draw.report.contains(n==3?"赤五条":"赤五万"));
            check(VisibleRack.inspect(RackReaderTest.board(f,0),n).faces==null);
            check(VisibleRack.inspect(RackReaderTest.board(Arrays.copyOf(f,12),0),n).faces==null);
            VisibleRack.Stability s=new VisibleRack.Stability();
            check(!s.accept(wait,100));check(s.accept(wait,430));check(!s.accept(draw,760));
            check(s.accept(draw,1090));check(!s.accept(draw,2300));check(!s.accept(draw,2300));
            check(!s.accept(null,2500));check(!s.accept(draw,2600));s.reset();check(!s.accept(draw,2900));
            f[3]="5z";
            VisibleRack partial=VisibleRack.inspect(RackReaderTest.board(f,12),n);
            check(partial.faces!=null && partial.faces[3].equals("?") && partial.report.contains("第 4 张"));
            check(!s.accept(partial,3200) && s.accept(partial,3530));
            TableVision.Image im=RackReaderTest.board(held,0);
            for(int y=366;y<426;y++)Arrays.fill(im.rgb,y*im.w+5,y*im.w+43,0xffffff);
            check(Arrays.equals(VisibleRack.inspect(im,n).faces,held));
            Arrays.fill(im.rgb,450*im.w,470*im.w,0);check(VisibleRack.inspect(im,n).faces==null);
        }
        check(rejected("1m 2m 3m 4m 5m 6m 7m 8m 9m 1s 2s 3s 4s",3));
        check(rejected("0p 5p 5p 5p 5p 6p 7p 8p 9p 1s 2s 3s 4s",4));
        check(rejected("0p 0p 1p 2p 3p 6p 7p 8p 9p 1s 2s 3s 4s",4));
        check(rejected("? ? ? ? ? 6p 7p 8p 9p 1s 2s 3s 4s",4));
        check(rejected("1z 2z 3z 4z 8z 6p 7p 8p 9p 1s 2s 3s 4s",4));
        System.out.println("VisibleRackTest PASS · "+checks+" checks on synthetic inputs");
    }
}
