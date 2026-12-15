package dev.riichistyle.inject;

import java.util.Random;

/** Main-thread gate. All times are monotonic milliseconds. */
final class TurnGate {
    enum Kind {
        DRAW("摸牌回合"), WIN("和牌"), PASS("跳过"), ROUND("局内结算"),
        RESULT("整场结算"), REWARD("收益翻页"), NEXT("开下一场"), RECONNECT("重新连接"),
        RIICHI("立直"), CHI("吃"), PON("碰"), KAN("杠"), NORTH("拔北"), ABORT("九种九牌"),
        RON("荣和"), TSUMO("自摸"), PAUSE("禁止操作画面");
        boolean readOnly(){
            switch(this){
                case DRAW:case WIN:case PASS:case ROUND:case RESULT:case REWARD:case NEXT:case RECONNECT:return false;
                default:return true;
            }
        }
        final String title;
        Kind(String title){this.title=title;}
    }
    static final class Frame {
        final Kind kind;
        final String key,detail;
        final int x,y;
        Frame(Kind kind,String key,String detail,int x,int y){
            this.kind=kind;this.key=kind.name()+"/"+key;this.detail=detail;this.x=x;this.y=y;
        }
    }
    boolean play,round,results,rematch,recover,holding;
    long deadline;
    String status="仅识别";
    private final Random random;
    private String candidate,observed,blockedKey,heldKey,latest;
    private boolean unknownTouch;
    private long due,lastSeen=-1,lostAt=-1,retryAt;
    private int attempts,stableFrames;
    TurnGate(Random random){this.random=random;}
    boolean armed(){return play||round||results||rematch||recover;}
    void stop(){
        play=round=results=rematch=recover=holding=unknownTouch=false;
        deadline=0;blockedKey=heldKey=latest=null;lastSeen=-1;
        cancel();resetRecovery();status="已停止";
    }
    // A missing sample breaks continuous detection, but cannot prove a new turn or a reconnection.
    void cancel(){candidate=observed=null;stableFrames=0;lostAt=-1;}
    // Android masked actions. Only the final UP or CANCEL ends a multi-pointer gesture.
    void touch(int action){
        if(action==0){
            holding=true;cancel();heldKey=latest;unknownTouch=heldKey==null;
            status="手动接管 · 等待新局面";
        }else if(action==1 || action==3)holding=false;
    }
    void confirmRack(){cancel();blockedKey=null;}
    boolean expire(long now){
        if(deadline==0||now<deadline)return false;
        stop();status="计时结束 · 自动操作已关闭";return true;
    }
    boolean enabled(Kind kind){
        if(kind.readOnly())return false;
        switch(kind){
            case NEXT:return rematch;
            case ROUND:return round;
            case RESULT:case REWARD:return results;
            case RECONNECT:return recover;
            default:return play;
        }
    }
    Frame observe(Frame frame,boolean clear,long now,int low,int high){
        if(expire(now)||holding)return null;
        if(lastSeen>=0 && (now-lastSeen>1500 || now<lastSeen))cancel();
        lastSeen=now;
        if(!recover)resetRecovery();
        if(frame==null){
            cancel();status=clear?"等待完整画面":"识别不确定 · 暂停";return null;
        }
        if(!frame.key.equals(observed)){
            cancel();observed=frame.key;stableFrames=1;
            // Start the ten-second clock at the first sample, never across a capture gap.
            if(frame.kind==Kind.RECONNECT && recover)lostAt=now;
            status="等待画面稳定";return null;
        }
        if(++stableFrames<2)return null;
        latest=frame.key; // One transient mismatch must not release manual control.
        if(frame.kind!=Kind.RECONNECT)resetRecovery();
        if(unknownTouch){heldKey=frame.key;unknownTouch=false;}
        if(frame.key.equals(heldKey)){status="手动接管 · 等待新局面";return null;}
        heldKey=null;
        if(frame.key.equals(blockedKey)){status="已尝试 · 等待画面变化";return null;}
        blockedKey=null;
        if(!enabled(frame.kind)){candidate=null;status="试识别 · "+frame.detail;return null;}
        if(!frame.key.equals(candidate)){
            candidate=frame.key;int range=Math.max(0,high-low);
            due=now+low*100L+random.nextInt(range*100+1);
            if(frame.kind==Kind.RECONNECT){
                if(lostAt<0)lostAt=now;
                due=Math.max(due,Math.max(lostAt+10000,retryAt));
            }
            status="再次确认 · "+frame.detail;return null;
        }
        if(now<due){status=frame.detail+" · 等待 "+((due-now+999)/1000)+" 秒";return null;}
        candidate=null;
        if(frame.kind==Kind.RECONNECT){retryAt=now+(30000L<<Math.min(2,attempts));attempts++;}
        else blockedKey=frame.key;
        status="准备尝试 · "+frame.detail;return frame;
    }
    private void resetRecovery(){lostAt=-1;retryAt=0;attempts=0;}
}
