package com.codex.blacklight.compat;

import com.codex.blacklight.power.CombatScale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;

/** Re-evaluate the native attribute with every foreign modifier and its real
 * operation intact. Dividing a sanitized final value cannot undo clamping. */
public final class NativeAttributeBaseline {
    private NativeAttributeBaseline() {}
    /** Convert an absolute final delta to an additive modifier before third-party multipliers.
     * Vanilla applies all addends before both multiply-base and multiply-total. A foreign
     * zero multiplier must continue suppressing the attribute. */
    public static double additive(AttributeInstance attribute, double delta) {
        if (attribute == null || !Double.isFinite(delta)) return 0;
        double base = 1, total = 1;
        for (var modifier : attribute.getModifiers()) {
            switch (modifier.operation()) {
                case ADD_MULTIPLIED_BASE -> base += modifier.amount();
                case ADD_MULTIPLIED_TOTAL -> total *= 1 + modifier.amount();
                default -> { }
            }
        }
        double scale = base * total;
        return scale > 0 && Double.isFinite(delta / scale) ? delta / scale : 0;
    }
    public static double without(AttributeInstance attribute,ResourceLocation owned){
        if(attribute==null)return 0;
        var snapshot=new AttributeInstance(attribute.getAttribute(),ignored->{});
        snapshot.setBaseValue(attribute.getBaseValue());
        for(var modifier:attribute.getModifiers())if(!modifier.id().equals(owned))snapshot.addTransientModifier(modifier);
        double value=snapshot.getValue();return Double.isFinite(value)?Math.max(0,value):0;
    }
}
