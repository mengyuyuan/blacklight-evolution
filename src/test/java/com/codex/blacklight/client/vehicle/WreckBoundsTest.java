package com.codex.blacklight.client.vehicle;

import com.codex.blacklight.client.model.VehicleWreck;
import com.codex.blacklight.military.vehicle.VehicleDestruction.Chassis;
import com.codex.blacklight.military.vehicle.VehicleWreckImpulse;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WreckBoundsTest {
    @Test void movesWithEveryComponentAndContainsRotatingCorners(){
        for(var kind:Chassis.values()){
            var hit=new VehicleWreckImpulse(new Vec3(.035,-.27,.24),.72,.41,-24,.72,841);
            var wreck=new VehicleWreck(new VehicleBreakup(kind,hit),new Vec3(20001,128,-13148),37,84,18,71);
            for(int tick=0;tick<38;tick++){
                wreck.advance((x,y,z)->List.of(),false);
                if(tick%8!=0)continue;
                for(var part:wreck.components()){
                    var b=part.body();
                    for(float a:new float[]{0,.41f,1}){
                        var box=b.renderBounds(a);
                        var pos=b.position(a);
                        var rot=b.orientation(a);
                        var pts=b.shape().vertices;
                        Vector3f v=new Vector3f();
                        for(int i=0;i<pts.length;i+=3){
                            v.set(pts[i],pts[i+1],pts[i+2]).rotate(rot);
                            assertTrue(box.contains(pos.x+v.x,pos.y+v.y,pos.z+v.z));
                        }
                    }
                }
            }
        }
    }
}
