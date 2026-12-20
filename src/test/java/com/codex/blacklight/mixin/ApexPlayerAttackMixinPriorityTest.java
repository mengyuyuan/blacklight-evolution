package com.codex.blacklight.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.util.Annotations;

import static org.junit.jupiter.api.Assertions.*;

class ApexPlayerAttackMixinPriorityTest {
    private static final int ONE_PUNCH_CRAFTS_PRIORITY = 1000;

    @Test void bothPlayerDamageCallsCanWrapOnePunchCraftsAttackOverwrite() throws Exception {
        ClassNode node = new ClassNode();
        try (var input = getClass().getResourceAsStream("ApexPlayerAttackMixin.class")) {
            assertNotNull(input);
            new ClassReader(input).accept(node, ClassReader.SKIP_CODE);
        }
        // A same-priority overwrite fails injection validation even when require = 0.
        AnnotationNode mixin = Annotations.getInvisible(node, Mixin.class);
        assertNotNull(mixin);
        int priority = Annotations.getValue(mixin, "priority", 1000);
        assertTrue(priority > ONE_PUNCH_CRAFTS_PRIORITY, "Player.attack was overwritten at priority 1000");

        List<String> targets = new ArrayList<>();
        for (var handler : node.methods) {
            AnnotationNode wrap = Annotations.getVisible(handler, WrapOperation.class);
            if (wrap == null) continue;
            List<String> methods = Annotations.getValue(wrap, "method");
            if (!methods.contains("attack")) continue;
            List<AnnotationNode> points = Annotations.getValue(wrap, "at");
            for (var point : points) targets.add(Annotations.getValue(point, "target"));
        }
        String hurt = ";hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z";
        assertEquals(2, targets.size());
        assertTrue(targets.contains("Lnet/minecraft/world/entity/Entity" + hurt), "primary hit");
        assertTrue(targets.contains("Lnet/minecraft/world/entity/LivingEntity" + hurt), "sweep hit");
    }
}
