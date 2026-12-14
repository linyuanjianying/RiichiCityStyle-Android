package dev.riichistyle.inject;

import java.util.EnumSet;
import java.util.StringJoiner;
import dev.riichistyle.inject.TurnGate.Kind;

/** Selection is a draft. Only an explicit start grants execution for this snapshot. */
final class ActionPlan {
    enum Option {
        PLAY("无人值守", Kind.DRAW, Kind.WIN, Kind.PASS),
        ROUND("局内结算", Kind.ROUND),
        RESULTS("整场结束", Kind.RESULT, Kind.REWARD),
        NEXT("自动开下一场", Kind.NEXT),
        RECOVER("重连", Kind.RECONNECT);
        final String title;
        final Kind[] kinds;
        Option(String title, Kind... kinds) { this.title=title; this.kinds=kinds; }
        String available(TableVision vision) {
            StringJoiner labels=new StringJoiner("、");
            for (Kind k:kinds) if (ready(vision,k)) labels.add(ActionPlan.name(k));
            return labels.length()==0 ? "待校准" : labels.toString();
        }
    }
    private static String name(Kind k) { return k==Kind.DRAW ? "切牌" : k.title; }
    private static boolean ready(TableVision v, Kind k) {
        return !k.readOnly() && (k==Kind.DRAW ? v.drawReady() : v.markers.containsKey(k));
    }
    private final EnumSet<Kind> allowed=EnumSet.noneOf(Kind.class);
    final String summary;
    ActionPlan(TableVision vision, EnumSet<Option> selected) {
        StringJoiner active=new StringJoiner("、"), missing=new StringJoiner("、");
        for (Option option:selected) {
            for (Kind k:option.kinds) {
                if (ready(vision,k)) { allowed.add(k); active.add(name(k)); }
                else missing.add(name(k));
            }
        }
        summary=selected.isEmpty()?"先勾选需要的功能。勾选不会启动操作。":
                (active.length()>0?"可启动 · "+active:"尚无可执行项")+
                (missing.length()>0?"\n未校准，跳过 · "+missing:"");
    }
    boolean empty() { return allowed.isEmpty(); }
    boolean allows(Kind kind) { return allowed.contains(kind); }
    void arm(TurnGate gate) {
        gate.stop();
        gate.play=allows(Kind.DRAW)||allows(Kind.WIN)||allows(Kind.PASS);
        gate.round=allows(Kind.ROUND);
        gate.results=allows(Kind.RESULT)||allows(Kind.REWARD);
        gate.rematch=allows(Kind.NEXT);
        gate.recover=allows(Kind.RECONNECT);
    }
    TurnGate.Frame observe(TurnGate gate, TurnGate.Frame frame, boolean clear, long now, int low, int high) {
        if (frame!=null && !allows(frame.kind)) {
            gate.observe(null,false,now,low,high);
            gate.status="未启用 · "+name(frame.kind);
            return null;
        }
        return gate.observe(frame,clear,now,low,high);
    }
}
