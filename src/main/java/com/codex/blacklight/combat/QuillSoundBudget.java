package com.codex.blacklight.combat;

/** One main voice and at most one quieter spatial accent per shoulder-organ beat.
 * Clocks are per performer. A late accent cannot mask the next main voice. */
final class QuillSoundBudget {
    private final long[] main={-1,-1,-1},accent={-1,-1,-1};

    boolean allow(String cue,long tick,boolean lead){
        int i=switch(cue){
            case "quill_extract" -> 0;
            case "quill_return" -> 1;
            case "quill_merge" -> 2;
            default -> -1;
        };
        if(i<0)return true;
        long[] clock=lead?main:accent;
        long last=clock[i];
        if(last>=0&&tick>=last&&tick-last<(lead?3:5))return false;
        clock[i]=tick;
        return true;
    }
}
