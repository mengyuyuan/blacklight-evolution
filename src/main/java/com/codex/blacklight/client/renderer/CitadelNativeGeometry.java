package com.codex.blacklight.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * Zero-dependency reflective adapter for Citadel-style skeletal models
 * (e.g. Alex's Mobs, Ice & Fire, Cataclysm). Converts live Citadel part trees
 * into a read-only ModelPart metadata hierarchy and samples animated bone
 * matrices during entity rendering without mutating any foreign model state.
 */
public final class CitadelNativeGeometry extends HierarchicalModel<Mob> implements NativeGeometryMetadata {
    private static final String CITADEL_BASE = "com.github.alexthe666.citadel.client.model.basic.BasicEntityModel";
    private static final Map<EntityModel<?>, Optional<CitadelNativeGeometry>> CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private record Node(Object source, ModelPart part, Method transform,
                        Field showModel, Field scaleChildren, Field scaleX, Field scaleY, Field scaleZ,
                        List<Node> children) {}

    private final ModelPart root;
    private final List<Node> roots;
    private int cubeCount;
    private int jointCount;

    private CitadelNativeGeometry(ModelPart root, List<Node> roots, int cubeCount, int jointCount) {
        this.root = root;
        this.roots = roots;
        this.cubeCount = cubeCount;
        this.jointCount = jointCount;
    }

    static void clearCache() {
        CACHE.clear();
    }

    public static boolean isAdapted(EntityModel<?> model) {
        return resolve(model) != null;
    }

    static EntityModel<?> adapt(EntityModel<?> model) {
        CitadelNativeGeometry geom = resolve(model);
        return geom != null ? geom : model;
    }

    public static void capture(LivingEntity entity, EntityModel<?> sourceModel, PoseStack stack, int light, int overlay) {
        if (entity == null || sourceModel == null || stack == null || !com.codex.blacklight.infection.NativeInfection.active(entity)) return;
        CitadelNativeGeometry geom = resolve(sourceModel);
        if (geom == null) return;
        for (Node node : geom.roots) {
            captureNode(node, stack, light, overlay, 0);
        }
    }

    private static void captureNode(Node node, PoseStack stack, int light, int overlay, int depth) {
        if (depth > 96) return;
        if (!readBoolean(node.showModel, node.source, true)) return;
        stack.pushPose();
        try {
            if (node.transform != null) {
                node.transform.invoke(node.source, stack);
            }
            InfectedMorphology.capture(node.part, stack.last(), light, overlay, 0xffffffff);
            boolean scaleChildren = readBoolean(node.scaleChildren, node.source, false);
            if (!scaleChildren) {
                float sx = readFloat(node.scaleX, node.source, 1F);
                float sy = readFloat(node.scaleY, node.source, 1F);
                float sz = readFloat(node.scaleZ, node.source, 1F);
                if ((sx != 1F || sy != 1F || sz != 1F)
                        && Math.abs(sx) > 1e-4F && Math.abs(sy) > 1e-4F && Math.abs(sz) > 1e-4F) {
                    stack.scale(1F / sx, 1F / sy, 1F / sz);
                }
            }
            for (Node child : node.children) {
                captureNode(child, stack, light, overlay, depth + 1);
            }
        } catch (Throwable ignored) {
        } finally {
            stack.popPose();
        }
    }

    private static CitadelNativeGeometry resolve(EntityModel<?> model) {
        if (model == null || !isCitadelModel(model.getClass())) return null;
        return CACHE.computeIfAbsent(model, m -> Optional.ofNullable(build(m))).orElse(null);
    }

    private static boolean isCitadelModel(Class<?> type) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            if (CITADEL_BASE.equals(c.getName())) return true;
        }
        return false;
    }

    private static CitadelNativeGeometry build(EntityModel<?> model) {
        try {
            Method partsMethod = findMethod(model.getClass(), "parts");
            if (partsMethod == null) return null;
            Object raw = partsMethod.invoke(model);
            if (!(raw instanceof Iterable<?> iterable)) return null;

            Map<Object, String> fieldNames = collectPartFieldNames(model);
            Map<String, ModelPart> children = new LinkedHashMap<>();
            List<Node> rootNodes = new ArrayList<>();
            Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            int[] counters = new int[2]; // [cubes, joints]

            for (Object part : iterable) {
                if (part == null || !seen.add(part)) continue;
                String baseName = chooseName(part, fieldNames, counters[1]);
                String key = baseName;
                int suffix = 2;
                while (children.containsKey(key)) key = baseName + "_" + suffix++;
                Node built = buildNode(part, fieldNames, seen, counters, 0);
                if (built != null) {
                    children.put(key, built.part);
                    rootNodes.add(built);
                }
            }
            if (counters[0] <= 0 || rootNodes.isEmpty()) return null;
            ModelPart rootPart = new ModelPart(List.of(), children);
            return new CitadelNativeGeometry(rootPart, List.copyOf(rootNodes), counters[0], counters[1]);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Node buildNode(Object source, Map<Object, String> fieldNames, Set<Object> seen, int[] counters, int depth) {
        if (depth > 96) return null;
        counters[1]++;
        List<ModelPart.Cube> cubes = new ArrayList<>();
        Object rawCubes = readObject(findField(source.getClass(), "cubeList"), source);
        if (rawCubes instanceof Iterable<?> cubeIter) {
            for (Object box : cubeIter) {
                if (box == null) continue;
                float x1 = readFloat(findField(box.getClass(), "posX1"), box, Float.NaN);
                float y1 = readFloat(findField(box.getClass(), "posY1"), box, Float.NaN);
                float z1 = readFloat(findField(box.getClass(), "posZ1"), box, Float.NaN);
                float x2 = readFloat(findField(box.getClass(), "posX2"), box, Float.NaN);
                float y2 = readFloat(findField(box.getClass(), "posY2"), box, Float.NaN);
                float z2 = readFloat(findField(box.getClass(), "posZ2"), box, Float.NaN);
                if (!Float.isFinite(x1) || !Float.isFinite(y1) || !Float.isFinite(z1)
                        || !Float.isFinite(x2) || !Float.isFinite(y2) || !Float.isFinite(z2)) continue;
                float minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
                float minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
                float minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
                if (maxX - minX < 0.5F || maxY - minY < 0.5F || maxZ - minZ < 0.5F) continue;
                cubes.add(new ModelPart.Cube(0, 0, minX, minY, minZ, maxX - minX, maxY - minY, maxZ - minZ,
                        0, 0, 0, false, 64, 64, EnumSet.allOf(Direction.class)));
                counters[0]++;
            }
        }

        Map<String, ModelPart> childParts = new LinkedHashMap<>();
        List<Node> childNodes = new ArrayList<>();
        Object rawChildren = readObject(findField(source.getClass(), "childModels"), source);
        if (rawChildren instanceof Iterable<?> childIter) {
            for (Object child : childIter) {
                if (child == null || !seen.add(child)) continue;
                String baseName = chooseName(child, fieldNames, counters[1]);
                String key = baseName;
                int suffix = 2;
                while (childParts.containsKey(key)) key = baseName + "_" + suffix++;
                Node builtChild = buildNode(child, fieldNames, seen, counters, depth + 1);
                if (builtChild != null) {
                    childParts.put(key, builtChild.part);
                    childNodes.add(builtChild);
                }
            }
        }

        ModelPart part = new ModelPart(cubes, childParts);
        float px = readFloat(findField(source.getClass(), "defaultPositionX"), source,
                readFloat(findField(source.getClass(), "rotationPointX"), source, 0F));
        float py = readFloat(findField(source.getClass(), "defaultPositionY"), source,
                readFloat(findField(source.getClass(), "rotationPointY"), source, 0F));
        float pz = readFloat(findField(source.getClass(), "defaultPositionZ"), source,
                readFloat(findField(source.getClass(), "rotationPointZ"), source, 0F));
        float rx = readFloat(findField(source.getClass(), "defaultRotationX"), source,
                readFloat(findField(source.getClass(), "rotateAngleX"), source, 0F));
        float ry = readFloat(findField(source.getClass(), "defaultRotationY"), source,
                readFloat(findField(source.getClass(), "rotateAngleY"), source, 0F));
        float rz = readFloat(findField(source.getClass(), "defaultRotationZ"), source,
                readFloat(findField(source.getClass(), "rotateAngleZ"), source, 0F));
        PartPose rest = PartPose.offsetAndRotation(px, py, pz, rx, ry, rz);
        part.setInitialPose(rest);
        part.loadPose(rest);

        Field sx = findField(source.getClass(), "scaleX");
        Field sy = findField(source.getClass(), "scaleY");
        Field sz = findField(source.getClass(), "scaleZ");
        part.xScale = readFloat(sx, source, 1F);
        part.yScale = readFloat(sy, source, 1F);
        part.zScale = readFloat(sz, source, 1F);

        Method transform = findMethod(source.getClass(), "translateAndRotate", PoseStack.class);
        if (transform == null) transform = findMethod(source.getClass(), "translateRotate", PoseStack.class);
        Field show = findField(source.getClass(), "showModel");
        Field scaleKids = findField(source.getClass(), "scaleChildren");
        return new Node(source, part, transform, show, scaleKids, sx, sy, sz, List.copyOf(childNodes));
    }

    private static Map<Object, String> collectPartFieldNames(EntityModel<?> model) {
        Map<Object, String> names = new IdentityHashMap<>();
        for (Class<?> c = model.getClass(); c != null && !Object.class.equals(c); c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
                try {
                    if (!f.trySetAccessible()) continue;
                    Object val = f.get(model);
                    if (val != null && !names.containsKey(val)) {
                        names.put(val, f.getName());
                    }
                } catch (Throwable ignored) {}
            }
        }
        return names;
    }

    private static String chooseName(Object part, Map<Object, String> fieldNames, int fallbackId) {
        String field = fieldNames.get(part);
        if (field != null && !field.isBlank()) return field;
        Object rawBoxName = readObject(findField(part.getClass(), "boxName"), part);
        if (rawBoxName instanceof String s && !s.isBlank()) return s;
        return "part_" + fallbackId;
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                if (f.trySetAccessible()) return f;
            } catch (NoSuchFieldException | RuntimeException ignored) {}
        }
        return null;
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... params) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                if (m.trySetAccessible()) return m;
            } catch (NoSuchMethodException | RuntimeException ignored) {}
        }
        return null;
    }

    private static Object readObject(Field f, Object target) {
        if (f == null) return null;
        try { return f.get(target); } catch (Throwable ignored) { return null; }
    }

    private static float readFloat(Field f, Object target, float fallback) {
        if (f == null) return fallback;
        try { return f.getFloat(target); } catch (Throwable ignored) { return fallback; }
    }

    private static boolean readBoolean(Field f, Object target, boolean fallback) {
        if (f == null) return fallback;
        try { return f.getBoolean(target); } catch (Throwable ignored) { return fallback; }
    }

    public int cubeCount() { return cubeCount; }
    public int jointCount() { return jointCount; }
    @Override public ModelPart root() { return root; }
    @Override public void setupAnim(Mob entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {}
}
