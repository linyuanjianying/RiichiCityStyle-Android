package dev.riichistyle.inject;

/** Immutable dimensions of the current game surface, normalized to 540 pixels high. */
final class TableVision {
    static final int HEIGHT=540, MAX_WIDTH=1800;
    final int width;
    static boolean supports(int width){return width>=HEIGHT && width<=MAX_WIDTH;}
    TableVision(int width){
        if(!supports(width))throw new IllegalArgumentException("不支持此画面尺寸");
        this.width=width;
    }
    static final class Image {
        final int w;
        final int[] rgb;
        Image(int w,int[] rgb){
            if(!supports(w) || rgb==null || rgb.length!=w*HEIGHT)throw new IllegalArgumentException("画面尺寸不匹配");
            this.w=w;this.rgb=rgb;
        }
    }
    interface Policy {int choose(String[] tiles)throws Exception;}
    static final class Result {
        final TurnGate.Frame frame;
        final String message;
        Result(TurnGate.Frame frame,String message){this.frame=frame;this.message=message;}
    }
}
