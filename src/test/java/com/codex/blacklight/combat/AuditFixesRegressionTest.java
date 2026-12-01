package com.codex.blacklight.combat;

import com.codex.blacklight.client.renderer.WeaponTrailRenderer;
import com.codex.blacklight.movement.MovementState;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.event.IModBusEvent;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuditFixesRegressionTest {
    @Test
    void heavySlowMotionOverlappingTriggersRestoreToNormal() {
        HeavySlowMotion.restore();
        Object server = new Object();
        try {
            HeavySlowMotion.triggerOwner(server, 1);
            assertFalse(HeavySlowMotion.tickOwner(server)); // delay -> 0
            assertTrue(HeavySlowMotion.tickOwner(server)); // activates slow motion, remaining -> 4

            // Second overlapping trigger while already slowed must only extend remaining, not reset delay.
            HeavySlowMotion.triggerOwner(server, 2);
            boolean activeAfter = true;
            for (int i = 0; i < 6; i++) {
                activeAfter = HeavySlowMotion.tickOwner(server);
            }
            assertFalse(activeAfter, "Overlapping HeavySlowMotion triggers must never strand slow motion active");
        } finally {
            HeavySlowMotion.restore();
        }
    }

    @Test
    void weaponTrailRendererHitstopShiftUpdatesStartedTimestamp() throws Exception {
        Class<?> sampleClass = Class.forName("com.codex.blacklight.client.renderer.WeaponTrailRenderer$Sample");
        Constructor<?> ctor = sampleClass.getDeclaredConstructor(
                double.class, long.class, int.class, PowerForm.class, Vec3.class, Vec3.class);
        ctor.setAccessible(true);
        Object sample = ctor.newInstance(100.0, 90L, 4, PowerForm.BLADE, new Vec3(0, 1, 0), new Vec3(0, 2, 0));

        @SuppressWarnings("unchecked")
        ArrayDeque<Object> deque = new ArrayDeque<>();
        deque.add(sample);

        Method shiftMethod = WeaponTrailRenderer.class.getDeclaredMethod(
                "shiftFrozenSamples", ArrayDeque.class, long.class, int.class, double.class, long.class);
        shiftMethod.setAccessible(true);
        shiftMethod.invoke(null, deque, 90L, 4, 6.0, 96L);

        Object shifted = deque.peekFirst();
        assertNotNull(shifted);
        Method timeGetter = sampleClass.getDeclaredMethod("time");
        Method actionGetter = sampleClass.getDeclaredMethod("action");
        timeGetter.setAccessible(true);
        actionGetter.setAccessible(true);
        assertEquals(106.0, (double) timeGetter.invoke(shifted), 1e-6);
        assertEquals(96L, (long) actionGetter.invoke(shifted));
    }

    @Test
    void movementStateModeTogglePreservesCooldownAndAirDashes() throws Exception {
        MovementState state = new MovementState();
        state.beginHop();
        var airDashesField = MovementState.class.getDeclaredField("airDashes");
        airDashesField.setAccessible(true);
        airDashesField.setInt(state, 0);
        assertFalse(state.canHop());
        assertFalse(state.canAirDash(), "All air dashes spent before toggle");

        state.resetForModeToggle();
        assertFalse(state.canHop(), "hopCooldown must survive mode toggle");
        assertFalse(state.canAirDash(), "spent airDashes must not be refilled on mode toggle");

        for (int i = 0; i < 24; i++) state.tickHop();
        assertTrue(state.canHop(), "hopCooldown should still expire cleanly after 24 ticks");

        state.reset();
        assertTrue(state.canAirDash(), "full reset restores airDashes");
    }

    @Test
    void clawCombatStateEnforcesWeaponSwitchRateLimit() {
        ClawCombatState state = new ClawCombatState();
        assertTrue(state.canSwitchWeapon(0), "Initial switch must succeed cleanly even at tickCount=0");
        state.markWeaponSwitched(100);
        assertFalse(state.canSwitchWeapon(100));
        assertFalse(state.canSwitchWeapon(102));
        assertTrue(state.canSwitchWeapon(103));
    }

    @Test
    void generatedModMetadataAllowsCompatibleModpackVersions() throws Exception {
        Path generated = Path.of("build/generated/sources/modMetadata/META-INF/mods.toml");
        String toml;
        if (Files.isRegularFile(generated)) {
            toml = Files.readString(generated);
        } else {
            try (var in = AuditFixesRegressionTest.class.getClassLoader().getResourceAsStream("META-INF/mods.toml")) {
                assertNotNull(in, "META-INF/mods.toml should be present on classpath or in build/generated");
                toml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        assertTrue(toml.contains("versionRange=\"[47.1.0,)\""), "Forge range must be relaxed to [47.1.0,)");
        assertTrue(toml.contains("versionRange=\"[4.4,5)\""), "GeckoLib range must be relaxed to [4.4,5)");
        assertTrue(toml.contains("versionRange=\"[0,)\""), "Optional ParCool dependency must accept any version");
        assertFalse(toml.contains("47.4.10"), "Must not lock Forge to 47.4.10 in mods.toml");
        assertFalse(toml.contains("4.8.4"), "Must not lock GeckoLib to 4.8.4 in mods.toml");
        assertFalse(toml.contains("3.4.3.3"), "Must not lock ParCool to 3.4.3.3 in mods.toml");
    }

    private static String eventBusSubscriberBus(ClassLoader cl, String className) throws Exception {
        String resource = className.replace('.', '/') + ".class";
        String[] found = {null};
        try (var in = cl.getResourceAsStream(resource)) {
            assertNotNull(in, "Missing class bytecode for " + className);
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (!"Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;".equals(descriptor)) {
                        return null;
                    }
                    found[0] = "FORGE"; // Forge's default value for @EventBusSubscriber.bus()
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitEnum(String name, String desc, String value) {
                            if ("bus".equals(name)) {
                                found[0] = value;
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return found[0];
    }

    @Test
    void modBusEventsUseExplicitBusModForOlderForge() throws Exception {
        ClassLoader cl = AuditFixesRegressionTest.class.getClassLoader();
        List<String> gameBusClasses = List.of(
                "com.codex.blacklight.client.ClientClawEvents",
                "com.codex.blacklight.client.ClientMovementEvents",
                "com.codex.blacklight.client.DisguiseControls",
                "com.codex.blacklight.client.UtilityPowerControls",
                "com.codex.blacklight.client.VehicleControls",
                "com.codex.blacklight.client.camera.SourceCameraDepthOfField",
                "com.codex.blacklight.client.renderer.VisionPowerRenderer",
                "com.codex.blacklight.firearms.FirearmControls"
        );
        for (String name : gameBusClasses) {
            String bus = eventBusSubscriberBus(cl, name);
            assertNotNull(bus, name + " should remain an EventBusSubscriber");
            assertEquals("FORGE", bus, name + " outer class belongs on FORGE bus");
            Class<?> cls = Class.forName(name, false, cl);
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isAnnotationPresent(SubscribeEvent.class) && m.getParameterCount() == 1) {
                    assertFalse(IModBusEvent.class.isAssignableFrom(m.getParameterTypes()[0]),
                            name + "#" + m.getName() + " handles IModBusEvent on FORGE bus");
                }
            }
        }
        List<String> modBusClasses = List.of(
                "com.codex.blacklight.client.ClientParticleEvents",
                "com.codex.blacklight.client.GreeneSpawnEggClientColors",
                "com.codex.blacklight.client.ClientClawEvents$Registration",
                "com.codex.blacklight.client.ClientMovementEvents$MovementKeyRegistration",
                "com.codex.blacklight.client.DisguiseControls$Registration",
                "com.codex.blacklight.client.UtilityPowerControls$UtilityKeyRegistration",
                "com.codex.blacklight.client.VehicleControls$Registration",
                "com.codex.blacklight.client.camera.SourceCameraDepthOfField$ReloadEvents",
                "com.codex.blacklight.client.renderer.VisionPowerRenderer$Reload",
                "com.codex.blacklight.firearms.FirearmControls$Registration"
        );
        for (String name : modBusClasses) {
            String bus = eventBusSubscriberBus(cl, name);
            assertNotNull(bus, name + " must be annotated with @EventBusSubscriber");
            assertEquals("MOD", bus, name + " must declare bus = Bus.MOD");
            Class<?> cls = Class.forName(name, false, cl);
            boolean foundModEvent = false;
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isAnnotationPresent(SubscribeEvent.class) && m.getParameterCount() == 1) {
                    assertTrue(IModBusEvent.class.isAssignableFrom(m.getParameterTypes()[0]),
                            name + "#" + m.getName() + " is on MOD bus but does not handle an IModBusEvent");
                    foundModEvent = true;
                }
            }
            assertTrue(foundModEvent, name + " must handle at least one IModBusEvent");
        }
    }

    @Test
    void coreVanillaMixinsUseChainableMixinExtrasInsteadOfRedirectOrModifyConstant() throws Exception {
        ClassLoader cl = AuditFixesRegressionTest.class.getClassLoader();
        for (String name : List.of(
                "com.codex.blacklight.mixin.HeavySlowMotionServerMixin",
                "com.codex.blacklight.mixin.WingFlightFloatingMixin",
                "com.codex.blacklight.mixin.ServerEntityTickMixin",
                "com.codex.blacklight.mixin.BulletdiveBlockFeedbackMixin",
                "com.codex.blacklight.mixin.ScaledAbsorptionMixin"
        )) {
            String resource = name.replace('.', '/') + ".class";
            try (var in = cl.getResourceAsStream(resource)) {
                assertNotNull(in, "Missing mixin bytecode for " + name);
                new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(int access, String mName, String desc, String sig, String[] ex) {
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public AnnotationVisitor visitAnnotation(String annotationDesc, boolean visible) {
                                assertNotEquals("Lorg/spongepowered/asm/mixin/injection/ModifyConstant;", annotationDesc,
                                        name + "#" + mName + " must not use non-chainable @ModifyConstant");
                                assertNotEquals("Lorg/spongepowered/asm/mixin/injection/Redirect;", annotationDesc,
                                        name + "#" + mName + " must not use non-chainable @Redirect");
                                return null;
                            }
                        };
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
        }
    }
}
