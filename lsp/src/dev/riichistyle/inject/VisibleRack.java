package dev.riichistyle.inject;

import dev.riichistyle.manager.TablePolicy;

/** Display-only reading of the player's visible row. No action, policy or coordinates. */
final class VisibleRack {
    final String[] faces;
    final String report,label;
    private VisibleRack(String[] faces,String report,String label){
        this.faces=faces;this.report=report;this.label=label;
    }
    private static VisibleRack unavailable(String reason){return new VisibleRack(null,reason,"等待读牌");}
    static VisibleRack inspect(TableVision.Image image,int players){
        return fromFaces(RackReader.visibleFaces(image),players);
    }
    static VisibleRack fromFaces(String[] row,int players){
        if(players!=3 && players!=4)return unavailable("请核对人数");
        if(row==null || (row.length!=13 && row.length!=14))return unavailable("未找到完整手牌行，请核对默认牌面和遮挡");
        int[] copies=new int[34];boolean[] red=new boolean[3];
        int known=0;
        StringBuilder names=new StringBuilder(),missing=new StringBuilder();
        String[] faces=row.clone();
        for(int i=0;i<faces.length;i++){
            String face=faces[i];
            if(i==13)names.append("\n摸牌 · ");
            else if(i!=0)names.append(i==5 || i==10?'\n':' ');
            if("-".equals(face) || "?".equals(face)){
                if(missing.length()>0)missing.append('、');
                missing.append(i+1);faces[i]="?";names.append('？');continue;
            }
            String name=TablePolicy.tileName(face);
            if(name.isEmpty())return unavailable("存在无效牌码");
            int suit="mpsz".indexOf(face.charAt(1)),rank=face.charAt(0)-'0';
            if(players==3 && suit==0 && rank!=1 && rank!=9)return unavailable("三麻牌种不符，请核对人数或牌面");
            if(rank==0){
                if(red[suit])return unavailable("同色赤五重复，请核对牌面");
                red[suit]=true;rank=5;
            }
            if(++copies[suit*9+rank-1]>4)return unavailable("同一种牌超过四张，请核对画面");
            names.append(name);known++;
        }
        if(known<row.length-4)return unavailable("看不清的牌过多，请核对牌面和遮挡");
        String summary="画面只读 · 已识别 "+known+" / "+row.length+" 张";
        String report=summary+"\n"+names;
        if(missing.length()>0)report+="\n待核对第 "+missing+" 张，？表示未认清";
        return new VisibleRack(faces,report,known+"/"+row.length+" 张 · 只读\n"+names);
    }
    static final class Stability {
        private String key;
        private long time;
        void reset(){key=null;}
        boolean accept(VisibleRack result,long now){
            if(result==null || result.faces==null){reset();return false;}
            String identity=String.join(" ",result.faces);
            boolean stable=identity.equals(key) && now>time && now-time<=1000;
            key=identity;time=now;return stable;
        }
    }
}
