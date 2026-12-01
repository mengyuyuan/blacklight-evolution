package com.codex.blacklight.combat;

import com.codex.blacklight.client.renderer.WeaponTrailRenderer;
import com.codex.blacklight.movement.MovementState;
import com.codex.blacklight.power.PowerForm;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.IModBusEvent;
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
        Object server = new Object();
        float[] rate = {20F};
        var rates = new HeavySlowMotion.RateAccess() {
            @Override public float tickrate() { return rate[0]; }
            @Override public boolean isSprinting() { return false; }
            @Override public boolean isFrozen() { return false; }
            @Override public void setTickRate(float next) { rate[0] = next; }
        };

        HeavySlowMotion.trigger(server, rates, 1);
        HeavySlowMotion.tick(server, rates); // delay -> 0
        assertEquals(20F, rate[0], 1e-6F);
        HeavySlowMotion.tick(server, rates); // activates SLOW, remaining -> 4
        assertEquals(10F, rate[0], 1e-6F);

        // Second overlapping trigger while already slowed must only extend remaining, not reset delay.
        HeavySlowMotion.trigger(server, rates, 2);
        for (int i = 0; i < 6; i++) {
            HeavySlowMotion.tick(server, rates);
        }
        assertEquals(20F, rate[0], 1e-6F, "Overlapping HeavySlowMotion triggers must never strand tickrate at 10F");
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
        Path generated = Path.of("build/generated/sources/modMetadata/META-INF/neoforge.mods.toml");
        String toml;
        if (Files.isRegularFile(generated)) {
            toml = Files.readString(generated);
        } else {
            try (var in = AuditFixesRegressionTest.class.getClassLoader().getResourceAsStream("META-INF/neoforge.mods.toml")) {
                assertNotNull(in, "META-INF/neoforge.mods.toml should be present on classpath or in build/generated");
                toml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
        assertTrue(toml.contains("versionRange=\"[21.1.0,)\""), "NeoForge range must be relaxed to [21.1.0,)");
        assertTrue(toml.contains("versionRange=\"[4.5,)\""), "GeckoLib range must be relaxed to [4.5,)");
        assertTrue(toml.contains("versionRange=\"[0,)\""), "Optional ParCool dependency must accept any version");
        assertFalse(toml.contains("21.1.244"), "Must not lock NeoForge to 21.1.244 in neoforge.mods.toml");
        assertFalse(toml.contains("4.9.2"), "Must not lock GeckoLib to 4.9.2 in neoforge.mods.toml");
        assertFalse(toml.contains("3.4.3.3"), "Must not lock ParCool to 3.4.3.3 in neoforge.mods.toml");
    }

    @Test
    void modBusEventsUseExplicitBusModForOlderNeoForge() throws Exception {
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
            Class<?> cls = Class.forName(name, false, cl);
            EventBusSubscriber sub = cls.getAnnotation(EventBusSubscriber.class);
            assertNotNull(sub, name + " should remain an EventBusSubscriber");
            assertEquals(EventBusSubscriber.Bus.GAME, sub.bus(), name + " outer class belongs on GAME bus");
            for (Method m : cls.getDeclaredMethods()) {
                if (m.isAnnotationPresent(SubscribeEvent.class) && m.getParameterCount() == 1) {
                    assertFalse(IModBusEvent.class.isAssignableFrom(m.getParameterTypes()[0]),
                            name + "#" + m.getName() + " handles IModBusEvent on GAME bus");
                }
            }
        }
        List<String> modBusClasses = List.of(
                "com.codex.blacklight.client.ClientParticleEvents",
                "com.codex.blacklight.client.GreeneSpawnEggClientColors",
                "com.codex.blacklight.client.ClientClawEvents$ModEvents",
                "com.codex.blacklight.client.ClientMovementEvents$ModEvents",
                "com.codex.blacklight.client.DisguiseControls$ModEvents",
                "com.codex.blacklight.client.UtilityPowerControls$ModEvents",
                "com.codex.blacklight.client.VehicleControls$ModEvents",
                "com.codex.blacklight.client.camera.SourceCameraDepthOfField$ReloadEvents",
                "com.codex.blacklight.client.renderer.VisionPowerRenderer$ReloadEvents",
                "com.codex.blacklight.firearms.FirearmControls$ModEvents"
        );
        for (String name : modBusClasses) {
            Class<?> cls = Class.forName(name, false, cl);
            EventBusSubscriber sub = cls.getAnnotation(EventBusSubscriber.class);
            assertNotNull(sub, name + " must be annotated with @EventBusSubscriber");
            assertEquals(EventBusSubscriber.Bus.MOD, sub.bus(), name + " must declare bus = Bus.MOD");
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
                "com.codex.blacklight.mixin.WingFlightFloatingMixin",
                "com.codex.blacklight.mixin.BulletdiveBlockFeedbackMixin",
                "com.codex.blacklight.mixin.AdaptivePlayerDamageMixin"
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
