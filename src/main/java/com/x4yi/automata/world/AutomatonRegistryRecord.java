package com.x4yi.automata.world;

import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.nbt.NBTTagCompound;

public final class AutomatonRegistryRecord {

    public enum LifecycleState {
        ACTIVE,
        DOWNED,
        UNLOADED,
        TERMINATED,
        SRP_CONVERTED,
        REMOVED_EXTERNAL;

        public boolean isTerminal() {
            return this == TERMINATED || this == SRP_CONVERTED || this == REMOVED_EXTERNAL;
        }

        public static LifecycleState parse(String raw) {
            if (raw == null || raw.isEmpty()) {
                return UNLOADED;
            }
            try {
                return valueOf(raw);
            } catch (IllegalArgumentException ignored) {
                return UNLOADED;
            }
        }
    }

    private static final String NBT_BOT_UUID = "BotUUID";
    private static final String NBT_OWNER_UUID = "OwnerUUID";
    private static final String NBT_NAME = "Name";
    private static final String NBT_DIMENSION = "Dim";
    private static final String NBT_X = "X";
    private static final String NBT_Y = "Y";
    private static final String NBT_Z = "Z";
    private static final String NBT_DOWNED = "Downed";
    private static final String NBT_STATE = "State";
    private static final String NBT_LAST_SEEN = "LastSeen";
    private static final String NBT_LAST_REASON = "LastReason";
    private static final String NBT_LAST_CALLER = "LastCaller";

    private final UUID botUuid;
    @Nullable
    private UUID ownerUuid;
    private String name;
    private int dimension;
    private double x;
    private double y;
    private double z;
    private boolean downed;
    private LifecycleState state;
    private long lastSeenWorldTime;
    private String lastEventReason;
    private String lastEventCaller;

    public AutomatonRegistryRecord(
            UUID botUuid,
            @Nullable UUID ownerUuid,
            String name,
            int dimension,
            double x,
            double y,
            double z,
            boolean downed,
            LifecycleState state,
            long lastSeenWorldTime,
            String lastEventReason,
            String lastEventCaller) {
        this.botUuid = botUuid;
        this.ownerUuid = ownerUuid;
        this.name = name == null ? "" : name;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.downed = downed;
        this.state = state == null ? LifecycleState.ACTIVE : state;
        this.lastSeenWorldTime = lastSeenWorldTime;
        this.lastEventReason = lastEventReason == null ? "" : lastEventReason;
        this.lastEventCaller = lastEventCaller == null ? "" : lastEventCaller;
    }

    public UUID getBotUuid() {
        return botUuid;
    }

    @Nullable
    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public String getName() {
        return name;
    }

    public int getDimension() {
        return dimension;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public boolean isDowned() {
        return downed;
    }

    public LifecycleState getState() {
        return state;
    }

    public long getLastSeenWorldTime() {
        return lastSeenWorldTime;
    }

    public String getLastEventReason() {
        return lastEventReason;
    }

    public String getLastEventCaller() {
        return lastEventCaller;
    }

    void updateLocationAndState(
            @Nullable UUID ownerUuid,
            String name,
            int dimension,
            double x,
            double y,
            double z,
            boolean downed,
            LifecycleState state,
            long lastSeenWorldTime) {
        this.ownerUuid = ownerUuid;
        this.name = name == null ? "" : name;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.downed = downed;
        this.state = state;
        this.lastSeenWorldTime = lastSeenWorldTime;
    }

    boolean updateEvent(String reason, String caller) {
        String nextReason = reason == null ? "" : reason;
        String nextCaller = caller == null ? "" : caller;
        if (nextReason.equals(lastEventReason) && nextCaller.equals(lastEventCaller)) {
            return false;
        }
        this.lastEventReason = nextReason;
        this.lastEventCaller = nextCaller;
        return true;
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound entry = new NBTTagCompound();
        entry.setUniqueId(NBT_BOT_UUID, botUuid);
        if (ownerUuid != null) {
            entry.setUniqueId(NBT_OWNER_UUID, ownerUuid);
        }
        entry.setString(NBT_NAME, name);
        entry.setInteger(NBT_DIMENSION, dimension);
        entry.setDouble(NBT_X, x);
        entry.setDouble(NBT_Y, y);
        entry.setDouble(NBT_Z, z);
        entry.setBoolean(NBT_DOWNED, downed);
        entry.setString(NBT_STATE, state.name());
        entry.setLong(NBT_LAST_SEEN, lastSeenWorldTime);
        if (!lastEventReason.isEmpty()) {
            entry.setString(NBT_LAST_REASON, lastEventReason);
        }
        if (!lastEventCaller.isEmpty()) {
            entry.setString(NBT_LAST_CALLER, lastEventCaller);
        }
        return entry;
    }

    @Nullable
    public static AutomatonRegistryRecord readFromNBT(NBTTagCompound entry) {
        if (entry == null || !entry.hasUniqueId(NBT_BOT_UUID)) {
            return null;
        }
        UUID botUuid = entry.getUniqueId(NBT_BOT_UUID);
        UUID ownerUuid = entry.hasUniqueId(NBT_OWNER_UUID) ? entry.getUniqueId(NBT_OWNER_UUID) : null;
        return new AutomatonRegistryRecord(
                botUuid,
                ownerUuid,
                entry.getString(NBT_NAME),
                entry.getInteger(NBT_DIMENSION),
                entry.getDouble(NBT_X),
                entry.getDouble(NBT_Y),
                entry.getDouble(NBT_Z),
                entry.getBoolean(NBT_DOWNED),
                LifecycleState.parse(entry.getString(NBT_STATE)),
                entry.getLong(NBT_LAST_SEEN),
                entry.getString(NBT_LAST_REASON),
                entry.getString(NBT_LAST_CALLER));
    }
}
