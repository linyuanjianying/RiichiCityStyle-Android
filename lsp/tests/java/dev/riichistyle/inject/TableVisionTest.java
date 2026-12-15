package dev.riichistyle.inject;

public final class TableVisionTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void reject(int width,int[] pixels){
        try{new TableVision.Image(width,pixels);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        for(int w:new int[]{540,960,1188,1200,1800}){
            check(TableVision.supports(w) && new TableVision(w).width==w);
            TableVision.Image empty=new TableVision.Image(w,new int[w*540]);
            check(VisibleRack.inspect(empty,3).faces==null);
            check(RackReader.inspect(empty,tiles->{throw new AssertionError();}).frame==null);
            check(RackReader.sample(empty,4,tiles->{throw new AssertionError();})==null);
            reject(w,new int[w*540-1]);reject(w,null);
        }
        for(int w:new int[]{-1,0,539,1801,Integer.MAX_VALUE}){
            check(!TableVision.supports(w));reject(w,new int[0]);
        }
        System.out.println("TableVisionTest OK: dimensions, blank frames and invalid buffers");
    }
}
