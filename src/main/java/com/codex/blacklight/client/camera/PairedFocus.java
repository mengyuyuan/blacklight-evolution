package com.codex.blacklight.client.camera;

/** Focal band in blocks. Both torsos stay in focus even when the camera is pushed in. */
final class PairedFocus {
    record Shot(double focus,double range,double aperture,double weight) {}
    private Shot shot;
    private double blend;
    void reset(){shot=null;blend=0;}
    Shot current(){return shot;}
    void update(double player,double receiver,double dt,double intensity){
        if(!Double.isFinite(player)||!Double.isFinite(receiver)||!Double.isFinite(intensity)
                ||!Double.isFinite(dt)||player<.45||receiver<.45||intensity<=0){reset();return;}
        double step=Math.max(0,Math.min(.25,dt));
        double weight=-Math.expm1(-step/.105);
        blend+=(1-blend)*weight;
        double middle=(player+receiver)*.5;
        double center=shot==null?middle:shot.focus()+(middle-shot.focus())*weight;
        // A sudden retraction should widen the band immediately, not blur the subject.
        double range=2.2+2*Math.max(Math.abs(center-player),Math.abs(center-receiver));
        shot=new Shot(center,range,1.65,Math.min(1,blend*.85*intensity));
    }
}
