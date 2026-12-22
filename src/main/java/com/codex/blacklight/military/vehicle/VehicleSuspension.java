package com.codex.blacklight.military.vehicle;

import java.util.Arrays;

/**
 * Visual ground contacts in blocks, with +Z forward and +X to the right.
 * The server must clear the tallest obstacle under the whole hull. For the
 * visible undercarriage we instead solve a support plane through the wheels
 * and give each spindle the residual height within its suspension travel.
 * This never writes to an entity's position, bounding box or seat data.
 */
public final class VehicleSuspension {
    public static final class Layout {
        private final double[] z;
        private final double[] weight;
        private final double halfTrack, meanZ, spread;
        private final boolean tracks;

        /** Stations are in the same order as the authored wheel bones. */
        public Layout(boolean tracks,double halfTrack,double... stations){
            if(stations.length<2||stations.length>32||!(halfTrack>.05)||!Double.isFinite(halfTrack))
                throw new IllegalArgumentException("Invalid suspension layout");
            this.tracks=tracks;
            this.halfTrack=halfTrack;
            z=stations.clone();
            weight=new double[z.length];
            double centre=0;
            for(int i=0;i<z.length;i++){
                if(!Double.isFinite(z[i])||(i>0&&tracks&&z[i]<=z[i-1]))
                    throw new IllegalArgumentException("Invalid suspension station");
                // On the truck, the tandem rear pair carries one bogie's load.
                weight[i]=!tracks&&z.length==3?(i==0?.5:.25):1d/z.length;
                centre+=weight[i]*z[i];
            }
            meanZ=centre;
            double span=0;
            for(int i=0;i<z.length;i++)span+=weight[i]*(z[i]-centre)*(z[i]-centre);
            if(!(span>.01))throw new IllegalArgumentException("No axle spacing");
            spread=span;
        }
        public double halfTrack(){return halfTrack;}
        public int size(){return z.length;}
        public double station(int i){return z[i];}
        public boolean tracks(){return tracks;}
        public int beltSamples(){return tracks?(size()-1)*4+1:0;}
        public double beltZ(int sample){
            int i=sample>>2;
            double t=(sample&3)*.25;
            return t==0?z[i]:z[i]+t*(z[i+1]-z[i]);
        }
    }

    private final Layout layout;
    private final double[] travel;
    private final double[] lower, tangent;
    private boolean contour;
    private double origin, pitch, roll;
    private boolean active;
    public VehicleSuspension(Layout layout){
        this.layout=layout;
        travel=new double[layout.size()*2];
        lower=new double[layout.beltSamples()*2];
        tangent=new double[lower.length];
    }
    public Layout layout(){return layout;}
    public double origin(){return origin;}
    public double pitch(){return pitch;}
    public double roll(){return roll;}
    public double travel(boolean right,int station){return travel[station+(right?layout.size():0)];}
    public boolean active(){return active;}
    public boolean hasContour(){return contour;}
    public double lower(boolean right,int i){return lower[i+(right?layout.beltSamples():0)];}
    public double tangent(boolean right,int i){return tangent[i+(right?layout.beltSamples():0)];}

    public void flat(double height) {
        origin=Double.isFinite(height)?height:0;
        pitch=roll=0;
        active=false;
        Arrays.fill(travel,0);
        contour=false;
    }

    /** Stations on the left, then on the right. Absolute heights are
     * interpolated before fitting so packet Y steps do not kick the rig twice. */
    public void fit(double[] previous,double[] current,double fraction,double vehicleY){
        fit(previous,current,fraction,vehicleY,null,null);
    }

    public void fit(double[] previous,double[] current,double fraction,double vehicleY,
                    double[] oldRoad,double[] road){
        contour=false;
        if(previous.length!=travel.length||current.length!=travel.length)
            throw new IllegalArgumentException("Unexpected wheel count");
        if(!Double.isFinite(vehicleY)||!Double.isFinite(fraction)){flat(vehicleY);return;}
        int count=layout.size();
        double t=clamp(fraction,0,1);
        double mean=0,longitudinal=0,lateral=0;
        for(int i=0;i<count;i++){
            double left=previous[i]+t*(current[i]-previous[i])-vehicleY;
            double right=previous[i+count]+t*(current[i+count]-previous[i+count])-vehicleY;
            if(!Double.isFinite(left)||!Double.isFinite(right)||Math.abs(left)>1.8||Math.abs(right)>1.8){
                flat(vehicleY);return;
            }
            travel[i]=left;
            travel[i+count]=right;
            double average=(left+right)*.5*layout.weight[i];
            mean+=average;
            longitudinal+=average*(layout.z[i]-layout.meanZ);
            lateral+=(right-left)*layout.weight[i];
        }
        double dz=clamp(longitudinal/layout.spread,-.206,.206);
        double dx=clamp(lateral/(2*layout.halfTrack),-.16,.16);
        double y=mean-layout.meanZ*dz;
        double compression=layout.tracks?.215:.245;
        double droop=layout.tracks?.27:.31;
        // No axle can push through its bump stop. Above the limit, lift
        // the frame and let the opposite wheels unload or span the crest.
        for(int i=0;i<count;i++){
            double base=layout.z[i]*dz;
            double l=travel[i]+layout.halfTrack*dx-base;
            double r=travel[i+count]-layout.halfTrack*dx-base;
            travel[i]=l;
            travel[i+count]=r;
            y=Math.max(y,Math.max(l,r)-compression);
        }
        y=clamp(y,-1.04,1.04);
        origin=vehicleY+y;
        double a=-Math.asin(dz);
        double b=Math.asin(dx/Math.cos(a));
        pitch=Math.toDegrees(a);
        roll=Math.toDegrees(b);
        double vertical=Math.cos(a)*Math.cos(b);
        active=false;
        for(int i=0;i<travel.length;i++){
            double delta=clamp((travel[i]-y)/vertical,-droop,compression);
            travel[i]=Math.abs(delta)<1e-6?0:delta;
            active|=travel[i]!=0;
        }
        if(layout.tracks){
            if(active){
                limitArticulation(0);
                limitArticulation(count);
            }
            if(oldRoad!=null&&road!=null&&oldRoad.length==lower.length&&road.length==lower.length){
                for(int side=0;side<2;side++){
                    int off=side*layout.beltSamples();
                    double plane=origin+(side==0?-1:1)*layout.halfTrack*dx;
                    for(int j=0;j<layout.beltSamples();j++){
                        int k=off+j;
                        double h=oldRoad[k]+(road[k]-oldRoad[k])*t;
                        if(!Double.isFinite(h)){flat(vehicleY);return;}
                        double r=(h-plane-layout.beltZ(j)*dz)/vertical;
                        lower[k]=clamp(r,-droop,compression+.045);
                        // On flat terrain and broad slopes skip the spline entirely.
                        active|=Math.abs(r)>.0001;
                    }
                }
                if(active){
                    contour=true;
                    tension(0);
                    tension(1);
                }
            }
        }
    }
    // A step often falls between two axles. Use four samples per span, then
    // pull the chain taut across the concave gaps without lowering a crest.
    // The end hubs follow the same curve as the links on the return arcs.
    private void tension(int side){
        int base=side*layout.beltSamples(),end=base+layout.beltSamples()-1;
        int wheel=side*layout.size();
        for(int i=0;i<layout.size();i++){
            int k=base+i*4;
            lower[k]=Math.max(lower[k],travel[wheel+i]);
        }
        final double bend=.123;
        for(int i=base+1;i<=end;i++)lower[i]=Math.max(lower[i],lower[i-1]-bend);
        for(int i=end-1;i>=base;i--)lower[i]=Math.max(lower[i],lower[i+1]-bend);
        for(int round=0;round<3;round++){
            double before=lower[base];
            for(int i=base+1;i<end;i++){
                double h=lower[i];
                lower[i]=Math.max(h,.5*(before+lower[i+1]));
                before=h;
            }
        }
        tangent[base]=tangent[end]=0;
        for(int i=base+1;i<end;i++){
            double back=lower[i]-lower[i-1],next=lower[i+1]-lower[i];
            tangent[i]=back*next>0?2*back*next/(back+next):0;
        }
        for(int i=0;i<layout.size();i++)travel[wheel+i]=lower[base+i*4];
    }

    /** A tensioned chain bridges deep dips between adjacent contact points. */
    private void limitArticulation(int start){
        int last=start+layout.size()-1;
        for(int i=start+1;i<=last;i++)
            travel[i]=Math.max(travel[i],travel[i-1]-.275);
        for(int i=last-1;i>=start;i--)
            travel[i]=Math.max(travel[i],travel[i+1]-.275);
    }
    private static double clamp(double v,double lo,double hi){return Math.max(lo,Math.min(hi,v));}
}
