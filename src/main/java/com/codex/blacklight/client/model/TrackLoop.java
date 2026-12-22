package com.codex.blacklight.client.model;

import com.codex.blacklight.military.vehicle.VehicleSuspension;
import com.google.gson.JsonObject;
import net.minecraft.client.model.geom.ModelPart;

/**
 * A complete track in parent-relative model units. The lower run moves
 * towards -Z at road speed, the return run towards +Z. The two arcs meet
 * both runs tangentially. Each shoe owns its contact pad and hinge details.
 */
final class TrackLoop {
    final double pitch;
    private final int teeth;
    private final double centerY;
    private final double span;
    private final double radius;
    private final double halfTurn;
    private final double length;
    private final ModelPart[] shoes;

    TrackLoop(JsonObject rig, double parentY) {
        span = rig.get("span").getAsDouble() * 16;
        radius = rig.get("radius").getAsDouble() * 16;
        centerY = (rig.get("centerY").getAsDouble() - parentY) * 16;
        halfTurn = Math.PI * radius;
        length = 2 * (span + halfTurn);
        int count = rig.get("count").getAsInt();
        if (!(span > 0 && radius > 0 && Double.isFinite(length) && Double.isFinite(centerY))
                || count < 8 || count > 256) {
            throw new IllegalArgumentException("Invalid track geometry");
        }
        teeth = rig.get("teeth").getAsInt();
        if (teeth < 4 || teeth >= count) throw new IllegalArgumentException("Invalid sprocket");
        shoes = new ModelPart[count];
        pitch = length / count;
    }

    /** Pitch circle in block coordinates, without any rounded asset radius. */
    double pitchRadius() {
        return pitch * teeth / (32 * Math.PI);
    }

    void attach(int index, ModelPart shoe) {
        if (index < 0 || index >= shoes.length || shoes[index] != null) {
            throw new IllegalArgumentException("Invalid track link " + index);
        }
        shoes[index] = shoe;
    }

    void checkComplete() {
        for (var shoe : shoes) {
            if (shoe == null) throw new IllegalArgumentException("Incomplete track loop");
        }
    }

    void pose(double blocks) {
        pose(blocks,null,false);
    }

    void pose(double blocks,VehicleSuspension suspension,boolean right) {
        double start = (blocks * 16) % length;
        if (start < 0) start += length;
        for (int i = 0; i < shoes.length; i++) {
            ModelPart shoe = shoes[i];
            double s = start + i * pitch;
            if (s >= length) s -= length;
            shoe.zScale=1;
            if (s < span) {
                shoe.y = (float) (centerY - radius);
                shoe.z = (float) (span * .5 - s);
                shoe.xRot = 0;
            } else if (s < span + halfTurn) {
                double a = (s - span) / radius;
                shoe.y = (float) (centerY - radius * Math.cos(a));
                shoe.z = (float) (-span * .5 - radius * Math.sin(a));
                shoe.xRot = (float) a;
            } else if (s < span * 2 + halfTurn) {
                shoe.y = (float) (centerY + radius);
                shoe.z = (float) (s - span * 1.5 - halfTurn);
                shoe.xRot = (float) Math.PI;
            } else {
                double a = (s - span * 2 - halfTurn) / radius;
                shoe.y = (float) (centerY + radius * Math.cos(a));
                shoe.z = (float) (span * .5 + radius * Math.sin(a));
                shoe.xRot = (float) (Math.PI + a);
            }
            if(suspension!=null&&suspension.active()){
                if(s<span)follow(shoe,suspension,right,false);
                else if(s<span+halfTurn)shoe.y+=16*suspension.travel(right,0);
                else if(s<span*2+halfTurn)follow(shoe,suspension,right,true);
                else shoe.y+=16*suspension.travel(right,suspension.layout().size()-1);
            }
        }
    }

    // Tangency on both end arcs is exact. The top run bridges the bogies
    // under tension, while the ground run touches each spindle's low point.
    private void follow(ModelPart shoe,VehicleSuspension suspension,boolean right,boolean top){
        var layout=suspension.layout();
        double z=shoe.z/16d;
        int lo=0,hi=layout.size()-1;
        if(!top){
            while(lo+1<hi&&z>layout.station(lo+1))lo++;
            hi=lo+1;
        }
        double ds=layout.station(hi)-layout.station(lo);
        double t=Math.max(0,Math.min(1,(z-layout.station(lo))/ds));
        double a=suspension.travel(right,lo),b=suspension.travel(right,hi);
        double ma=0,mb=0;
        if(!top&&suspension.hasContour()){
            double u=t*4;
            int segment=Math.min(3,(int)u);
            int k=4*lo+segment;
            ds*=.25;
            t=u-segment;
            a=suspension.lower(right,k);
            b=suspension.lower(right,k+1);
            ma=suspension.tangent(right,k);
            mb=suspension.tangent(right,k+1);
        }
        double offset=a+(b-a)*t*t*(3-2*t)+t*(1-t)*((1-t)*ma-t*mb);
        double slope=(6*(b-a)*t*(1-t)+ma*(1-t)*(1-3*t)+mb*t*(3*t-2))/ds;
        shoe.y+=(float)(16*offset);
        shoe.xRot-=(float)Math.atan(slope);
        // Maintain projected shoe coverage on the incline, avoiding light
        // leaks between the pins and preserving the sprocket phase.
        shoe.zScale=(float)Math.sqrt(1+slope*slope);
    }
}
