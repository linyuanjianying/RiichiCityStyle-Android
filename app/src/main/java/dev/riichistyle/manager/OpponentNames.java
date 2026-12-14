package dev.riichistyle.manager;

import java.util.Map;

/** Only seat labels, presets and explicit user input may be persisted. */
final class OpponentNames {
    static final int SEATS=0, PRESET=1, CUSTOM=2, ORIGINAL=3;
    private final boolean[] originals=new boolean[5];
    static String modeKey(int n){return "name_mode_"+n;}
    static String key(int n,int index){return "alias_"+n+"_"+index;}
    static String[] custom(Map<String,?> saved,int n){
        String[] values=new String[n-1];
        for(int i=0;i<values.length;i++){
            String k=key(n,i);
            // A saved empty string deliberately shadows the corresponding legacy value.
            values[i]=Replay.displayName(saved.get(saved.containsKey(k)?k:"alias"+i));
        }
        return values;
    }
    void useOriginals(int n,boolean use){originals[n]=use;}
    int mode(Map<String,?> saved,int n){
        if(originals[n])return ORIGINAL;
        Object mode=saved.get(modeKey(n));
        if(mode instanceof Integer){
            int value=(Integer)mode;
            return value==CUSTOM || value==PRESET?value:SEATS;
        }
        for(String name:custom(saved,n))if(!name.isEmpty())return CUSTOM;
        return SEATS;
    }
    static String[] resolve(int mode,String[] seats,String[] preset,String[] custom,Replay frame,boolean overlay){
        String[] result=seats.clone();
        String[] names=null;
        if(mode==PRESET)names=preset;
        if(mode==CUSTOM)names=custom;
        if(mode==ORIGINAL && !overlay && frame!=null && frame.players==seats.length+1)names=frame.opponentNames();
        if(names!=null)for(int i=0;i<result.length && i<names.length;i++){
            String safe=Replay.displayName(names[i]);
            if(!safe.isEmpty())result[i]=safe;
        }
        return result;
    }
}
