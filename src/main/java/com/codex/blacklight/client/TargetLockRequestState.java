package com.codex.blacklight.client;

/** Prediction survives network latency; only the matching acknowledgement can settle a request. */
public final class TargetLockRequestState {
    private int requestId,desiredId=-1,acknowledgedId=-1,desiredRegion=-1,acknowledgedRegion=-1;
    private boolean pending,attachmentObserved;
    private final com.codex.blacklight.combat.TargetSight sight = new com.codex.blacklight.combat.TargetSight();
    private boolean manualCamera;
    public enum Feedback { NONE, LOCK, SWITCH }
    private Feedback feedback = Feedback.NONE;

    public boolean retainSight(boolean visible, boolean aircraft, long tick) {
        return sight.retain(visible, aircraft, tick);
    }
    public boolean retainAircraftSight(boolean visible, long tick) { return retainSight(visible,true,tick); }
    public boolean obscured() { return sight.obscured(); }

    /** An explicit new choice may frame the target. The first manual look
     * takes over for this entire choice, including during a delayed reply. */
    public void manualLook() { if (desiredId >= 0) manualCamera = true; }
    public boolean manualCamera() { return manualCamera; }
    public boolean followCamera() {
        return desiredId >= 0 && !pending && !manualCamera && !obscured();
    }
    public Feedback feedback() { return feedback; }
    public int requestId(){return requestId;}
    public int desiredId(){return desiredId;}
    public int acknowledgedId(){return acknowledgedId;}
    public int desiredRegion(){return desiredRegion;}
    public int acknowledgedRegion(){return acknowledgedRegion;}
    public boolean pending(){return pending;}
    public int request(int id){return request(id,-1);}
    public int request(int id,int region) {
        if(region< -1||region>=com.codex.blacklight.combat.SpiderAnatomy.NAMES.size()||id<0&&region!=-1)throw new IllegalArgumentException("Invalid target region");
        if(id< -1)throw new IllegalArgumentException("Invalid target ID");
        requestId=requestId==Integer.MAX_VALUE?1:requestId+1;
        sight.reset();
        manualCamera = false;
        feedback = Feedback.NONE;
        desiredId=id;desiredRegion=region;pending=true;attachmentObserved=false;return requestId;
    }
    public boolean acknowledge(int sequence,int acceptedId){return acknowledge(sequence,acceptedId,-1);}
    public boolean acknowledge(int sequence,int acceptedId,int acceptedRegion) {
        if(!pending||sequence!=requestId||acceptedId< -1||acceptedRegion< -1||acceptedRegion>=com.codex.blacklight.combat.SpiderAnatomy.NAMES.size()||acceptedId<0&&acceptedRegion!=-1)return false;
        boolean changed = acceptedId!=acknowledgedId || acceptedRegion!=acknowledgedRegion;
        boolean exact = acceptedId>=0 && acceptedId==desiredId && acceptedRegion==desiredRegion;
        feedback = !exact || !changed ? Feedback.NONE : acknowledgedId<0 ? Feedback.LOCK : Feedback.SWITCH;
        acknowledgedId=desiredId=acceptedId;acknowledgedRegion=desiredRegion=acceptedRegion;pending=false;attachmentObserved=false;return true;
    }
    /** Synced attachments still deliver later server cleanup to the owner and observers. */
    public boolean observeAttachment(int id){return observeAttachment(id,-1);}
    public boolean observeAttachment(int id,int region) {
        if(pending)return false;
        if(id==desiredId&&region==desiredRegion){attachmentObserved=true;return false;}
        if(!attachmentObserved)return false;
        sight.reset();
        feedback=Feedback.NONE;
        desiredId=acknowledgedId=desiredRegion=acknowledgedRegion=-1;attachmentObserved=false;return true;
    }
    public void resetOwner() {
        sight.reset();
        manualCamera = false;
        feedback = Feedback.NONE;
        // Keep sequence monotonic across respawn/world changes, invalidating old replies.
        requestId=requestId==Integer.MAX_VALUE?1:requestId+1;
        desiredId=acknowledgedId=desiredRegion=acknowledgedRegion=-1;pending=false;attachmentObserved=false;
    }
}
