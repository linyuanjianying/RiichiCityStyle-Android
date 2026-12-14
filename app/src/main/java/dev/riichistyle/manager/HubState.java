package dev.riichistyle.manager;

/** State scoped to a single launcher task. No log or replay content is persisted. */
final class HubState {
    static final int HOME=0, ASSISTANT=1, LOGS=2, SETTINGS=3, COUNT=4;
    private final int[] offsets=new int[COUNT];
    int tab=HOME, players=4;
    boolean errors;
    static boolean rail(int dp){return dp>=600;}
    // Android returns this request code even if the picker outlives the Activity.
    enum ModelSlot {
        AKAGI_3(41,3,false), AKAGI_4(42,4,false), MORTAL_3(43,3,true), MORTAL_4(44,4,true);
        final int request,players;
        final boolean mortal;
        ModelSlot(int request,int players,boolean mortal){
            this.request=request;this.players=players;this.mortal=mortal;
        }
        static ModelSlot forPlayers(int players,boolean mortal){
            for(ModelSlot slot:values())if(slot.players==players && slot.mortal==mortal)return slot;
            throw new IllegalArgumentException("players");
        }
        static ModelSlot fromRequest(int request){
            for(ModelSlot slot:values())if(slot.request==request)return slot;
            return null;
        }
    }
    /** Only the foreground page observes a job. Keep no document or Activity in its result. */
    static final class Imports {
        static final class Job {
            final ModelSlot slot;
            boolean success;
            Job(ModelSlot slot){this.slot=slot;}
        }
        Job pending,finished;
        private Runnable observer;
        void attach(Runnable next){observer=next;next.run();}
        void detach(Runnable old){if(observer==old)observer=null;}
        Job begin(ModelSlot slot){
            if(slot==null || pending!=null || finished!=null)return null;
            pending=new Job(slot);
            if(observer!=null)observer.run();
            return pending;
        }
        void finish(Job job,boolean success){
            if(job==null || pending!=job)return;
            pending=null;finished=job;job.success=success;
            if(observer!=null)observer.run();
        }
        Job take(){Job result=finished;finished=null;return result;}
    }
    void switchTo(int destination,int y){
        if(destination<0||destination>=COUNT)return;
        offsets[tab]=destination==tab?0:Math.max(0,y);
        tab=destination;
    }
    int y(){return offsets[tab];}
    int[] snapshot(int y){
        offsets[tab]=Math.max(0,y);
        return new int[]{tab,players,errors?1:0,offsets[0],offsets[1],offsets[2],offsets[3]};
    }
    void restore(int[] values){
        if(values==null||values.length!=COUNT+3)return;
        tab=values[0]>=0&&values[0]<COUNT?values[0]:HOME;
        players=values[1]==3?3:4;
        errors=values[2]==1;
        for(int i=0;i<COUNT;i++)offsets[i]=Math.max(0,values[i+3]);
    }
}
