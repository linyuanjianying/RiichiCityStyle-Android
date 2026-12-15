package dev.riichistyle.inject;
import java.util.*;
import dev.riichistyle.manager.TablePolicy;
import dev.riichistyle.inject.TableVision.Image;

/** Surface analysis. Only practice mode exposes the detected center. */
final class RackReader {
    static final byte[][] refs=new byte[FaceFeatures.DATA.length][];
    static {for(int i=0;i<refs.length;i++)refs[i]=Base64.getDecoder().decode(FaceFeatures.DATA[i].substring(2));}
    static final class Stability {
        private String last;
        private long time;
        void reset(){last=null;}
        boolean accept(TableVision.Result result,long now){
            if(result.frame==null){reset();return false;}
            String key=result.frame.key+"/"+result.frame.detail;
            boolean ok=key.equals(last) && now>time && now-time<=1000;
            last=key;time=now;return ok;
        }
    }
    static final class Box {
        int l=9999,r,t=9999,b;
        void add(int x,int y){l=Math.min(x,l);r=Math.max(x,r);t=Math.min(y,t);b=Math.max(y,b);}
        int w(){return r-l+1;} int h(){return b-t+1;}
    }
    private static boolean light(int c){return (c>>16&255)>180 && (c>>8&255)>180 && (c&255)>155;}
    private static List<Box> detect(Image im){
        int w=im.w, start=360*w,n=im.rgb.length-start;
        boolean[] mask=new boolean[n];int[] queue=new int[n];
        for(int i=0;i<n;i++)mask[i]=light(im.rgb[start+i]);
        List<Box> boxes=new ArrayList<>();
        int[] offsets={-1,1,-w,w};
        for(int i=0;i<n;i++)if(mask[i]){
            Box box=new Box();int end=1;queue[0]=i;mask[i]=false;
            for(int j=0;j<end;j++){
                int p=queue[j],x=p%w;box.add(x,360+p/w);
                for(int d:offsets){int q=p+d;
                    if(q<0||q>=n||!mask[q]||(x==0&&d==-1)||(x==w-1&&d==1))continue;
                    mask[q]=false;queue[end++]=q;
                }
            }
            if(box.w()>=24 && box.w()<=90 && box.h()>box.w() && box.h()<=2*box.w() && end>box.w()*box.h()/4)boxes.add(box);
        }
        boxes.sort(Comparator.comparingInt(a->a.l));return boxes;
    }
    static String match(Image im,Box b){
        Box ink=new Box();int m=Math.max(2,b.w()/16);
        for(int y=b.t+m;y<=b.b-m;y++)for(int x=b.l+m;x<=b.r-m;x++){
            int c=im.rgb[y*im.w+x];if(30*(c>>16&255)+59*(c>>8&255)+11*(c&255)<17800)ink.add(x,y);
        }
        if(ink.w()<b.w()/3 || ink.h()<b.h()/3 || ink.w()<12 || ink.h()<16)return "-";
        int[] sample=new int[576];int k=0;
        for(int v=0;v<16;v++)for(int u=0;u<12;u++){
            int red=0,green=0,blue=0,n=0;
            for(int y=v*ink.h()/16;y<(v+1)*ink.h()/16;y++)for(int x=u*ink.w()/12;x<(u+1)*ink.w()/12;x++){
                int c=im.rgb[(ink.t+y)*im.w+ink.l+x];red+=c>>16&255;green+=c>>8&255;blue+=c&255;n++;
            }
            sample[k++]=red/n;sample[k++]=green/n;sample[k++]=blue/n;
        }
        int best=Integer.MAX_VALUE,second=best,id=-1;
        for(int i=0;i<refs.length;i++){
            int sum=0;for(int j=0;j<sample.length;j++){int d=sample[j]-(refs[i][j]&255);sum+=d*d;}
            int score=sum/sample.length;
            if(score<best){second=best;best=score;id=i;}else second=Math.min(score,second);
        }
        return best<3200 && second>best*1.18+90?FaceFeatures.DATA[id].substring(0,2):"-";
    }
    // Only after the regular matcher rejects a tile. A flat white patch is not a tile.
    private static String visibleFallback(Image im,Box b){
        int margin=Math.max(2,b.w()/14),top=b.t+b.h()/7,bottom=b.b-margin+1;
        int left=b.l+margin,right=b.r-margin+1;
        int w=right-left,h=bottom-top,green=0,dark=0,neutral=0;
        Box[] halves={new Box(),new Box()};
        int[] rows=new int[h];
        for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){
            int c=im.rgb[y*im.w+x],r=c>>16&255,g=c>>8&255,blue=c&255;
            if(r>=213 && r<=249 && Math.abs(r-g)<=10 && Math.abs(r-blue)<=12)neutral++;
            if(30*r+59*g+11*blue<17800)dark++;
            if(g-r>=27 && g-blue>=13 && r<184){
                halves[(y-top)*2/h].add(x,y);green++;rows[y-top]++;
            }
        }
        if(dark==0 && neutral>=w*h*99/100 && green==0){
            // A flat white rectangle alone is insufficient. Require the shaded rim
            // and a transition to the same light surface across most columns.
            int rim=0;
            for(int x=left;x<right;x++){
                int a=im.rgb[(b.t+Math.max(1,b.h()/32))*im.w+x];
                int v=a>>8&255;
                if(v>=178 && v<=207 && Math.abs((a>>16&255)-v)<12 &&
                   Math.abs((a&255)-v)<20 && (im.rgb[top*im.w+x]>>8&255)-v>=22)rim++;
            }
            return rim*10>=w*9?"5z":"-";
        }
        // Two narrow, centred green stalks, one above the other, with a clear gap.
        if(green<w*h/14 || green>w*h/4 || dark>green*3/2)return "-";
        for(Box part:halves){
            if(part.w()*7<b.w() || part.w()*3>b.w() || part.h()*3<h ||
               Math.abs(part.l+part.r-b.l-b.r)>b.w()/7)return "-";
        }
        if(Math.abs(halves[0].w()-halves[1].w())>3 || Math.abs(halves[0].h()-halves[1].h())>4)return "-";
        boolean gap=false;
        for(int y=h*2/5;y<h*3/5;y++)if(rows[y]<=1)gap=true;
        if(!gap)return "-";
        for(Box part:halves){
            int strong=0,thin=0;
            for(int y=part.t;y<=part.b;y++){
                if(rows[y-top]*4>=part.w()*3)strong++;
                if(rows[y-top]*3<=part.w()*2)thin++;
            }
            if(strong<2 || thin<3)return "-";
        }
        return "2s";
    }
    // Faces and bounds must belong to the same unique row in the same frame.
    private static final class Row {
        final List<Box> boxes;
        final String[] faces;
        Row(List<Box> boxes,String[] faces){this.boxes=boxes;this.faces=faces;}
    }
    private static Row locateRow(Image im){
        List<Box> all=detect(im);
        if(all.size()<13 || all.size()>64)return null;
        Row result=null;
        for(Box ref:all){
            List<Box> row=new ArrayList<>();
            for(Box b:all)if(Math.abs(b.t-ref.t)<=6 && Math.abs(b.h()-ref.h())<=6 && Math.abs(b.w()-ref.w())<=4)row.add(b);
            if(row.isEmpty() || row.get(0)!=ref)continue;
            String[] decoded=decode(im,row);
            if(decoded==null)continue;
            if(result!=null)return null;
            for(int i=0;i<decoded.length;i++)if("-".equals(decoded[i]))
                decoded[i]=visibleFallback(im,row.get(i));
            result=new Row(row,decoded);
        }
        return result;
    }
    static String[] visibleFaces(Image im){
        Row row=locateRow(im);return row==null?null:row.faces;
    }
    static String[] read(Image im){
        String[] f=visibleFaces(im);return f!=null && f.length==14?f:null;
    }
    private static String[] decode(Image im,List<Box> row){
        if(row.size()!=13 && row.size()!=14)return null;
        Box a=row.get(0);int span=row.get(12).l-a.l,step=(span+6)/12;
        if(step<a.w() || step>a.w()+8)return null;
        String[] faces=new String[row.size()];
        for(int i=0;i<row.size();i++){
            // Round the full distance once. Rounding each pitch accumulates up to 6 px.
            Box b=row.get(i);int dx=b.l-a.l-(i*span+6)/12;
            if(Math.abs(b.t-a.t)>6 || Math.abs(b.h()-a.h())>6 || Math.abs(b.w()-a.w())>4 ||
                (i<13?Math.abs(dx)>5:dx<5||dx>step))return null;
            faces[i]=match(im,b);
        }
        return faces;
    }
    static TableVision.Result inspect(Image im,TableVision.Policy policy)throws Exception{
        String[] faces=read(im);
        if(faces==null)return new TableVision.Result(null,"未定位到 13 张手牌和独立摸牌");
        String hand=String.join(" ",faces);
        if(hand.contains("-"))return new TableVision.Result(null,"未认全 · "+TablePolicy.names(faces));
        int i=policy.choose(faces);
        if(i<0 || i>=14)return new TableVision.Result(null,"无切牌建议 · "+TablePolicy.names(faces));
        return new TableVision.Result(new TurnGate.Frame(TurnGate.Kind.DRAW,hand,"建议打"+TablePolicy.tileName(faces[i])+" · 第 "+(i+1)+" 张",-1,-1),TablePolicy.names(faces));
    }

    static final class Sample {
        final String base,remaining;
        final TurnGate.Frame draw;
        Sample(String base,String remaining,TurnGate.Frame draw){this.base=base;this.remaining=remaining;this.draw=draw;}
    }
    static String sorted(String[] faces,int omit){
        List<String> items=new ArrayList<>();
        for(int i=0;i<faces.length;i++)if(i!=omit)items.add(faces[i]);
        Collections.sort(items);return String.join(" ",items);
    }
    static Sample sample(Image im,TableVision.Policy policy)throws Exception{
        return sample(im,4,policy);
    }
    static Sample sample(Image im,int players,TableVision.Policy policy)throws Exception{
        return sample(im,players,policy,null);
    }
    static Sample sample(Image im,int players,TableVision.Policy policy,StringBuilder trace)throws Exception{
        Row found=locateRow(im);
        if(found==null){if(trace!=null)trace.append("无法定位完整手牌行");return null;}
        List<Box> row=found.boxes;
        VisibleRack rack=VisibleRack.fromFaces(found.faces,players);
        if(trace!=null)trace.append(rack.report.replace("画面只读 · ","").replace('\n',' '));
        String[] f=rack.faces;
        if(f==null || Arrays.asList(f).contains("?"))return null;
        String base=sorted(f,13);
        if(f.length==13)return new Sample(base,null,null);
        int i=policy.choose(f);if(i<0 || i>=14)return null;
        Box b=row.get(i);
        return new Sample(base,sorted(f,i),new TurnGate.Frame(TurnGate.Kind.DRAW,String.join(" ",f),
            "打"+TablePolicy.tileName(f[i])+" · 第 "+(i+1)+" 张",(b.l+b.r)/2,(b.t+b.b)/2));
    }
    static final class Practice {
        String base,expected,seen,status="等待稳定的 13 张";
        long last=-1,until;
        int missingFrames;
        long lastComplete=-1;
        boolean done;
        TurnGate.Frame update(Sample s,long now,TurnGate gate,int low,int high){
            if(done)return null;
            if(expected!=null && now>=until){done=true;status="出牌未确认，已停止";return null;}
            if(last>=0 && (now<=last || now-last>1000)){
                base=seen=null;gate.cancel();lastComplete=-1;
            }
            last=now;
            if(missingFrames>0 && (lastComplete<0 || now-lastComplete>1000))base=null;
            if(s==null){
                // Never keep a timer or half a confirmation across an unreadable frame.
                seen=null;gate.cancel();
                if(++missingFrames>2)base=null;
                status=expected!=null?"等待出牌确认":base!=null?"画面变化，重新核对":"牌面不完整，等待 13 张";
                return null;
            }
            missingFrames=0;lastComplete=now;
            if(s.draw==null){
                gate.cancel();base=null;
                if(!s.base.equals(seen)){seen=s.base;status="核对 13 张";return null;}
                if(expected!=null){
                    done=!expected.equals(s.base);
                    status=expected.equals(s.base)?"画面已确认出牌":"剩余手牌不符，已停止";
                    expected=null;if(done)return null;
                }else status="等待独立摸牌";
                base=s.base;gate.confirmRack();return null;
            }
            seen=null;
            if(expected!=null){status="等待出牌确认";return null;}
            if(!s.base.equals(base)){
                status=base==null?"请手打一张后重新启动":"手牌有变化，等待 13 张";
                base=null;gate.cancel();return null;
            }
            TurnGate.Frame f=s.draw;
            String identity=f.key+"/"+f.x+"/"+f.y;
            TurnGate.Frame ready=gate.observe(new TurnGate.Frame(f.kind,identity,f.detail,f.x,f.y),false,now,low,high);
            status=gate.status;
            if(ready!=null){expected=s.remaining;until=now+4500;base=null;return f;}
            return null;
        }
    }
}
