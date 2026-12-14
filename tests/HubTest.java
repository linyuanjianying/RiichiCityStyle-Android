package dev.riichistyle.manager;

public final class HubTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        check(!HubState.rail(599) && HubState.rail(600) && HubState.rail(840));
        java.util.Set<Integer> codes=new java.util.HashSet<>();
        for(int n:new int[]{3,4})for(boolean mortal:new boolean[]{false,true}){
            HubState.ModelSlot slot=HubState.ModelSlot.forPlayers(n,mortal);
            check(codes.add(slot.request));
            HubState.ModelSlot restored=HubState.ModelSlot.fromRequest(slot.request);
            check(restored.players==n && restored.mortal==mortal);
        }
        for(int request:new int[]{-1,0,3,4,30,31,40,45,65535})check(HubState.ModelSlot.fromRequest(request)==null);
        try{HubState.ModelSlot.forPlayers(2,true);throw new AssertionError();}catch(IllegalArgumentException expected){}
        HubState.Imports imports=new HubState.Imports();
        int[] calls={0,0};
        Runnable first=()->calls[0]++, second=()->calls[1]++;
        imports.attach(first);
        HubState.Imports.Job a=imports.begin(HubState.ModelSlot.AKAGI_3);
        check(a!=null && imports.begin(HubState.ModelSlot.MORTAL_4)==null && calls[0]==2);
        imports.detach(first);
        imports.finish(a,true);
        imports.finish(a,false);
        check(imports.begin(HubState.ModelSlot.MORTAL_4)==null && calls[0]==2);
        imports.attach(second);
        check(imports.take()==a && a.success && imports.take()==null && calls[1]==1);
        HubState.Imports.Job b=imports.begin(HubState.ModelSlot.MORTAL_4);
        imports.detach(first);
        imports.finish(a,false);
        check(imports.pending==b && calls[1]==2);
        imports.finish(b,false);
        check(imports.take()==b && !b.success && calls[1]==3 && calls[0]==2);
        imports.detach(second);
        HubState state = new HubState();
        check(state.tab == HubState.HOME && state.players == 4 && !state.errors);
        state.players = 3;
        state.errors = true;
        for (int i=1; i<4; i++) state.switchTo(i, i*100);
        int[] saved = state.snapshot(400);
        state = new HubState();
        state.restore(saved);
        check(state.players == 3 && state.errors && state.tab == HubState.SETTINGS);
        for (int i=3; i>=0; i--) {
            check(state.y() == (i+1)*100);
            if (i>0) state.switchTo(i-1, state.y());
        }
        state.switchTo(-1, 17);
        check(state.y() == 100);
        state.switchTo(HubState.HOME, 100);
        check(state.y() == 0);
        state.restore(new int[]{8,5,4,-1,10,11,12});
        check(state.tab == 0 && state.y() == 0 && state.players == 4 && !state.errors);
        state.restore(null);
        state.restore(new int[]{1});
        check(state.tab == 0);
        System.out.println("HubTest OK (navigation, scroll, model tab, error filter, 600dp breakpoint)");
    }
}
