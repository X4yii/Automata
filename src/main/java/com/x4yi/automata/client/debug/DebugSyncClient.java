package com.x4yi.automata.client.debug;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathResult;
import com.x4yi.x4ui.common.network.UINetwork;

@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID, value = Side.CLIENT)
public final class DebugSyncClient {

    public static final double MAX_DEBUG_DISTANCE_SQ = 4096.0D;
    private static final long SINGLEPLAYER_SYNC_INTERVAL_MS = 100L;
    private static final long MULTIPLAYER_SYNC_INTERVAL_MS = 250L;
    private static final int MAX_DEBUG_BREAK_BLOCKS = 64;

    public static final class BotSnapshot {
        @Nullable
        public final PathResult path;
        public final long headBreakTarget;
        public final VoxelOutline.EdgeBuffer breakEdges;
        @Nullable
        public final String placeFailReason;
        public final int placeFailCount;
        public final long placeFailTarget;

        BotSnapshot(
                @Nullable PathResult path,
                long headBreakTarget,
                VoxelOutline.EdgeBuffer breakEdges,
                @Nullable String placeFailReason,
                int placeFailCount,
                long placeFailTarget) {
            this.path = path;
            this.headBreakTarget = headBreakTarget;
            this.breakEdges = breakEdges;
            this.placeFailReason = placeFailReason;
            this.placeFailCount = placeFailCount;
            this.placeFailTarget = placeFailTarget;
        }
    }

    public static final class ReservationGroup {
        public final int ownerEntityId;
        public final VoxelOutline.EdgeBuffer edges;

        ReservationGroup(int ownerEntityId, VoxelOutline.EdgeBuffer edges) {
            this.ownerEntityId = ownerEntityId;
            this.edges = edges;
        }
    }

    private static final VoxelOutline.EdgeBuffer EMPTY_EDGE_BUFFER = new VoxelOutline.EdgeBuffer();
    private static final List<VoxelOutline.EdgeBuffer> EDGE_BUFFER_POOL = new ArrayList<>();
    private static final Int2ObjectOpenHashMap<BotSnapshot> BOT_SNAPSHOTS = new Int2ObjectOpenHashMap<>();
    private static final List<ReservationGroup> RESERVATION_GROUPS = new ArrayList<>();
    private static final LongOpenHashSet SCRATCH_CELLS = new LongOpenHashSet(128);
    private static final LongOpenHashSet SCRATCH_SEEN_EDGES = new LongOpenHashSet(512);
    private static final Int2ObjectOpenHashMap<LongOpenHashSet> SCRATCH_BY_OWNER = new Int2ObjectOpenHashMap<>();
    private static final java.util.concurrent.atomic.AtomicInteger SYNC_EPOCH = new java.util.concurrent.atomic.AtomicInteger();

    private static int poolCursor;
    private static long nextSyncAtMs;
    private static boolean syncInFlight;

    private DebugSyncClient() {}

    @SubscribeEvent
    public static void onClientDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        SYNC_EPOCH.incrementAndGet();
        Minecraft.getMinecraft().addScheduledTask(DebugSyncClient::clear);
    }

    @SubscribeEvent
    public static void onWorldUnload(WorldEvent.Unload event) {
        if (event.getWorld() != null && event.getWorld().isRemote) {
            clear();
        }
    }

    public static boolean hasCachedData() {
        return !BOT_SNAPSHOTS.isEmpty() || !RESERVATION_GROUPS.isEmpty();
    }

    public static void clear() {
        SYNC_EPOCH.incrementAndGet();
        BOT_SNAPSHOTS.clear();
        RESERVATION_GROUPS.clear();
        SCRATCH_CELLS.clear();
        SCRATCH_SEEN_EDGES.clear();
        SCRATCH_BY_OWNER.clear();
        EDGE_BUFFER_POOL.clear();
        poolCursor = 0;
        nextSyncAtMs = 0L;
        syncInFlight = false;
    }

    private static VoxelOutline.EdgeBuffer borrowEdgeBuffer() {
        if (poolCursor < EDGE_BUFFER_POOL.size()) {
            VoxelOutline.EdgeBuffer buf = EDGE_BUFFER_POOL.get(poolCursor++);
            buf.clear();
            return buf;
        }
        VoxelOutline.EdgeBuffer created = new VoxelOutline.EdgeBuffer();
        EDGE_BUFFER_POOL.add(created);
        poolCursor++;
        return created;
    }

    @Nullable
    public static BotSnapshot getBotSnapshot(int entityId) {
        return BOT_SNAPSHOTS.get(entityId);
    }

    public static List<ReservationGroup> getReservationGroups() {
        return RESERVATION_GROUPS;
    }

    public static void maybeRequestSync(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (syncInFlight || now < nextSyncAtMs || !UINetwork.isServerSupported()) {
            return;
        }
        long interval = mc.isSingleplayer() ? SINGLEPLAYER_SYNC_INTERVAL_MS : MULTIPLAYER_SYNC_INTERVAL_MS;
        syncInFlight = true;
        nextSyncAtMs = now + interval;
        int requestEpoch = SYNC_EPOCH.get();
        UINetwork.request("automata:debug_sync", null, result -> mc.addScheduledTask(() -> {
            syncInFlight = false;
            if (requestEpoch != SYNC_EPOCH.get()) {
                return;
            }
            if (result != null && result.isOk() && result.getData() != null) {
                applyPayload(mc.player, result.getData());
            }
        }));
    }

    private static void applyPayload(@Nullable EntityPlayer player, NBTTagCompound root) {
        poolCursor = 0;
        BOT_SNAPSHOTS.clear();
        NBTTagList bots = root.getTagList("bots", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < bots.tagCount(); i++) {
            NBTTagCompound botTag = bots.getCompoundTagAt(i);
            int entityId = botTag.getInteger("id");
            PathResult path = null;
            if (botTag.hasKey("steps", Constants.NBT.TAG_BYTE_ARRAY)
                    && botTag.hasKey("actions", Constants.NBT.TAG_BYTE_ARRAY)) {
                long[] steps = unpackLongs(botTag.getByteArray("steps"));
                byte[] actions = botTag.getByteArray("actions");
                if (steps.length > 0 && steps.length == actions.length) {
                    path = new PathResult(steps, actions, true, 0, 0L);
                }
            }
            long headBreak = Long.MIN_VALUE;
            VoxelOutline.EdgeBuffer breakEdges = EMPTY_EDGE_BUFFER;
            if (botTag.hasKey("breaks", Constants.NBT.TAG_BYTE_ARRAY)) {
                long[] breaks = unpackLongs(botTag.getByteArray("breaks"));
                int count = Math.min(breaks.length, MAX_DEBUG_BREAK_BLOCKS);
                if (count > 0) {
                    headBreak = breaks[0];
                    if (count > 1) {
                        SCRATCH_CELLS.clear();
                        for (int b = 0; b < count; b++) {
                            SCRATCH_CELLS.add(breaks[b]);
                        }
                        breakEdges = borrowEdgeBuffer();
                        VoxelOutline.collectExteriorEdges(SCRATCH_CELLS, SCRATCH_SEEN_EDGES, breakEdges::add);
                    }
                }
            }
            String placeFailReason = botTag.hasKey("placeFail", Constants.NBT.TAG_STRING)
                    ? botTag.getString("placeFail")
                    : null;
            int placeFailCount = botTag.getInteger("placeFails");
            long placeFailTarget = botTag.hasKey("placeTarget", Constants.NBT.TAG_LONG)
                    ? botTag.getLong("placeTarget")
                    : Long.MIN_VALUE;
            BOT_SNAPSHOTS.put(entityId, new BotSnapshot(path, headBreak, breakEdges, placeFailReason, placeFailCount, placeFailTarget));
        }

        RESERVATION_GROUPS.clear();
        if (player == null
                || !root.hasKey("resPos", Constants.NBT.TAG_BYTE_ARRAY)
                || !root.hasKey("resOwner", Constants.NBT.TAG_INT_ARRAY)) {
            SCRATCH_BY_OWNER.clear();
            return;
        }
        long[] pos = unpackLongs(root.getByteArray("resPos"));
        int[] owners = root.getIntArray("resOwner");
        if (pos.length != owners.length || pos.length == 0) {
            SCRATCH_BY_OWNER.clear();
            return;
        }
        for (LongOpenHashSet set : SCRATCH_BY_OWNER.values()) {
            set.clear();
        }
        for (int i = 0; i < pos.length; i++) {
            long packed = pos[i];
            int x = PackedPos.unpackX(packed);
            int y = PackedPos.unpackY(packed);
            int z = PackedPos.unpackZ(packed);
            if (player.getDistanceSq(x + 0.5D, y + 0.5D, z + 0.5D) > MAX_DEBUG_DISTANCE_SQ) {
                continue;
            }
            int owner = owners[i];
            LongOpenHashSet set = SCRATCH_BY_OWNER.get(owner);
            if (set == null) {
                set = new LongOpenHashSet();
                SCRATCH_BY_OWNER.put(owner, set);
            }
            set.add(packed);
        }
        for (var it = SCRATCH_BY_OWNER.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            Int2ObjectMap.Entry<LongOpenHashSet> entry = it.next();
            LongOpenHashSet set = entry.getValue();
            if (set.isEmpty()) {
                it.remove();
                continue;
            }
            VoxelOutline.EdgeBuffer edgeBuf = borrowEdgeBuffer();
            VoxelOutline.collectExteriorEdges(set, SCRATCH_SEEN_EDGES, edgeBuf::add);
            if (edgeBuf.size() > 0) {
                RESERVATION_GROUPS.add(new ReservationGroup(entry.getIntKey(), edgeBuf));
            }
        }
    }

    private static long[] unpackLongs(byte[] raw) {
        int count = raw.length / 8;
        long[] out = new long[count];
        for (int i = 0; i < count; i++) {
            int base = i * 8;
            out[i] = ((long) (raw[base] & 0xFF) << 56)
                    | ((long) (raw[base + 1] & 0xFF) << 48)
                    | ((long) (raw[base + 2] & 0xFF) << 40)
                    | ((long) (raw[base + 3] & 0xFF) << 32)
                    | ((long) (raw[base + 4] & 0xFF) << 24)
                    | ((long) (raw[base + 5] & 0xFF) << 16)
                    | ((long) (raw[base + 6] & 0xFF) << 8)
                    | (long) (raw[base + 7] & 0xFF);
        }
        return out;
    }
}
