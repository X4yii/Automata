package com.x4yi.automata.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.AutomatonRegistryRecord.LifecycleState;

public class AutomatonRegistryData extends WorldSavedData {

    public static final String DATA_NAME = "automata_bot_registry";
    private static final String NBT_RECORDS = "Records";

    private final Map<UUID, AutomatonRegistryRecord> records = new LinkedHashMap<>();

    public AutomatonRegistryData() {
        super(DATA_NAME);
    }

    public AutomatonRegistryData(String name) {
        super(name);
    }

    @Nullable
    public static AutomatonRegistryData get(@Nullable World world) {
        if (world == null || world.isRemote) {
            return null;
        }
        MinecraftServer server = world.getMinecraftServer();
        World storageWorld = world;
        if (server != null) {
            WorldServer overworld = server.getWorld(0);
            if (overworld != null) {
                storageWorld = overworld;
            }
        }
        MapStorage storage = storageWorld.getMapStorage();
        if (storage == null) {
            return null;
        }
        AutomatonRegistryData data = (AutomatonRegistryData) storage.getOrLoadData(AutomatonRegistryData.class, DATA_NAME);
        if (data == null) {
            data = new AutomatonRegistryData();
            storage.setData(DATA_NAME, data);
        }
        return data;
    }

    public void recordActive(EntityAutomaton bot) {
        if (bot == null || bot.world == null || bot.world.isRemote) {
            return;
        }
        UUID uuid = bot.getUniqueID();
        UUID owner = bot.getOwnerUuid();
        String name = bot.getCustomNameTag();
        int dim = bot.world.provider.getDimension();
        boolean downed = bot.isDowned();
        LifecycleState nextState = downed ? LifecycleState.DOWNED : LifecycleState.ACTIVE;
        long now = bot.world.getTotalWorldTime();

        AutomatonRegistryRecord existing = records.get(uuid);
        if (existing == null) {
            records.put(uuid, new AutomatonRegistryRecord(
                    uuid, owner, name, dim, bot.posX, bot.posY, bot.posZ, downed, nextState, now, "", ""));
            markDirty();
            return;
        }

        boolean chunkChanged = (MathHelper.floor(existing.getX()) >> 4) != (MathHelper.floor(bot.posX) >> 4)
                || (MathHelper.floor(existing.getZ()) >> 4) != (MathHelper.floor(bot.posZ) >> 4);
        boolean metadataChanged = !equalsNullable(existing.getOwnerUuid(), owner)
                || !existing.getName().equals(name)
                || existing.getDimension() != dim
                || existing.isDowned() != downed
                || existing.getState() != nextState;

        existing.updateLocationAndState(owner, name, dim, bot.posX, bot.posY, bot.posZ, downed, nextState, now);
        if (chunkChanged || metadataChanged) {
            markDirty();
        }
    }

    public void recordUnloaded(EntityAutomaton bot) {
        if (bot == null || bot.world == null || bot.world.isRemote) {
            return;
        }
        UUID uuid = bot.getUniqueID();
        AutomatonRegistryRecord existing = records.get(uuid);
        int dim = bot.world.provider.getDimension();
        long now = bot.world.getTotalWorldTime();
        if (existing == null) {
            records.put(uuid, new AutomatonRegistryRecord(
                    uuid, bot.getOwnerUuid(), bot.getCustomNameTag(), dim,
                    bot.posX, bot.posY, bot.posZ, bot.isDowned(), LifecycleState.UNLOADED, now, "", ""));
            markDirty();
            return;
        }
        if (existing.getState().isTerminal()) {
            return;
        }
        existing.updateLocationAndState(
                bot.getOwnerUuid(), bot.getCustomNameTag(), dim,
                bot.posX, bot.posY, bot.posZ, bot.isDowned(), LifecycleState.UNLOADED, now);
        markDirty();
    }

    public void recordRemoval(EntityAutomaton bot, LifecycleState state, String reason, String caller) {
        if (bot == null || bot.world == null || bot.world.isRemote) {
            return;
        }
        UUID uuid = bot.getUniqueID();
        int dim = bot.world.provider.getDimension();
        long now = bot.world.getTotalWorldTime();
        records.put(uuid, new AutomatonRegistryRecord(
                uuid,
                bot.getOwnerUuid(),
                bot.getCustomNameTag(),
                dim,
                bot.posX,
                bot.posY,
                bot.posZ,
                bot.isDowned(),
                state,
                now,
                reason,
                caller));
        markDirty();
    }

    public void recordBlockedRemoval(EntityAutomaton bot, String caller) {
        if (bot == null || bot.world == null || bot.world.isRemote) {
            return;
        }
        recordActive(bot);
        AutomatonRegistryRecord record = records.get(bot.getUniqueID());
        if (record != null && record.updateEvent("BLOCKED_SET_DEAD", caller)) {
            markDirty();
        }
    }

    @Nullable
    public AutomatonRegistryRecord getRecord(UUID botUuid) {
        return records.get(botUuid);
    }

    public List<AutomatonRegistryRecord> getRecordsForOwner(@Nullable UUID ownerUuid, boolean includeAll) {
        if (records.isEmpty()) {
            return Collections.emptyList();
        }
        List<AutomatonRegistryRecord> result = new ArrayList<>();
        for (AutomatonRegistryRecord record : records.values()) {
            if (includeAll || (ownerUuid != null && ownerUuid.equals(record.getOwnerUuid()))) {
                result.add(record);
            }
        }
        result.sort(Comparator.comparingInt((AutomatonRegistryRecord r) -> r.getState().ordinal())
                .thenComparingLong(r -> -r.getLastSeenWorldTime()));
        return result;
    }

    public int getTotalRecordCount() {
        return records.size();
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        records.clear();
        if (!nbt.hasKey(NBT_RECORDS, Constants.NBT.TAG_LIST)) {
            return;
        }
        NBTTagList list = nbt.getTagList(NBT_RECORDS, Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            AutomatonRegistryRecord parsed = AutomatonRegistryRecord.readFromNBT(list.getCompoundTagAt(i));
            if (parsed != null) {
                records.put(parsed.getBotUuid(), parsed);
            }
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        NBTTagList list = new NBTTagList();
        for (AutomatonRegistryRecord record : records.values()) {
            list.appendTag(record.writeToNBT());
        }
        compound.setTag(NBT_RECORDS, list);
        return compound;
    }

    private static boolean equalsNullable(@Nullable UUID a, @Nullable UUID b) {
        return a == null ? b == null : a.equals(b);
    }
}
