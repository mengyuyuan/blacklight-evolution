package com.codex.blacklight.movement;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Client-populated pose snapshot kept free of client-only class references. */
public final class LocomotionVisualState {
    private static final Snapshot DEFAULT = new Snapshot(LocomotionDirection.FRONT, LocomotionPhase.IDLE, false, -1);
    private static final Map<Integer, Snapshot> SNAPSHOTS = new ConcurrentHashMap<>();

    private LocomotionVisualState() {
    }

    public static void set(int entityId, LocomotionDirection direction, LocomotionPhase phase) {
        set(entityId,direction,phase,false);
    }

    public static void set(int entityId,LocomotionDirection direction,LocomotionPhase phase,boolean sprint) {
        set(entityId,direction,phase,sprint,-1);
    }
    public static void set(int entityId,LocomotionDirection direction,LocomotionPhase phase,boolean sprint,double speed) {
        if (SNAPSHOTS.size() > 1024 && !SNAPSHOTS.containsKey(entityId)) SNAPSHOTS.clear();
        SNAPSHOTS.put(entityId,new Snapshot(direction,phase,sprint,speed));
    }

    public static Snapshot get(int entityId) {
        return SNAPSHOTS.getOrDefault(entityId, DEFAULT);
    }

    public static void remove(int entityId) {
        SNAPSHOTS.remove(entityId);
    }

    public static void clear() {
        SNAPSHOTS.clear();
    }

    public record Snapshot(LocomotionDirection direction, LocomotionPhase phase,boolean sprint,double speed) {
        public Snapshot(LocomotionDirection direction,LocomotionPhase phase,boolean sprint){this(direction,phase,sprint,-1);}
    }
}
