package com.x4yi.automata.coordination;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.navigation.PackedPos;

public final class ParkourSlotCoordinator {

    private static final long HEARTBEAT_TTL_TICKS = 20L;
    private static final long ACTIVE_JUMP_TTL_TICKS = 30L;
    private static final long MIN_DEPARTURE_SPACING_TICKS = 14L;
    private static final long MAX_QUEUE_STALL_TICKS = 80L;

    private static final double[] STAGING_ANGLES_DEG = {
        180.0D, 140.0D, -140.0D, 105.0D, -105.0D, 160.0D, -160.0D, 125.0D, -125.0D
    };
    private static final double[] STAGING_RADII = {
        2.0D, 2.5D, 2.5D, 2.9D, 2.9D, 3.4D, 3.4D, 3.9D, 3.9D
    };

    private static final Map<Integer, DimensionParkourState> DIMENSIONS = new ConcurrentHashMap<>();

    private ParkourSlotCoordinator() {}

    public record QueueDecision(
            boolean canProceed,
            int queueIndex,
            boolean queueStalled,
            double stageX,
            double stageZ,
            boolean hasStagingSpot) {

        public static final QueueDecision PROCEED = new QueueDecision(true, 0, false, 0.0D, 0.0D, false);
    }

    private static final class QueueMember {
        final int botId;
        long lastSeenTick;

        QueueMember(int botId, long lastSeenTick) {
            this.botId = botId;
            this.lastSeenTick = lastSeenTick;
        }
    }

    private static final class TakeoffQueue {
        final List<QueueMember> members = new ArrayList<>(4);
        long lastDepartureTick = Long.MIN_VALUE;
        long lastAdvanceTick = Long.MIN_VALUE;
    }

    private static final class ActiveJump {
        final int botId;
        final long takeoffKey;
        final long landingKey;
        final long expireTick;

        ActiveJump(int botId, long takeoffKey, long landingKey, long expireTick) {
            this.botId = botId;
            this.takeoffKey = takeoffKey;
            this.landingKey = landingKey;
            this.expireTick = expireTick;
        }
    }

    private static final class DimensionParkourState {
        final Long2ObjectOpenHashMap<TakeoffQueue> queues = new Long2ObjectOpenHashMap<>();
        final Int2ObjectOpenHashMap<ActiveJump> activeJumps = new Int2ObjectOpenHashMap<>();
        final Int2LongOpenHashMap botQueuedAt = new Int2LongOpenHashMap();

        DimensionParkourState() {
            botQueuedAt.defaultReturnValue(Long.MIN_VALUE);
        }
    }

    public static QueueDecision pollParkourTurn(
            World world,
            int botId,
            long takeoffKey,
            long landingKey,
            boolean landingOccupied,
            long nowTick) {
        int dim = world.provider.getDimension();
        DimensionParkourState state = DIMENSIONS.computeIfAbsent(dim, k -> new DimensionParkourState());
        synchronized (state) {
            pruneExpiredJumpsAndQueues(state, nowTick);

            long prevQueueKey = state.botQueuedAt.get(botId);
            if (prevQueueKey != Long.MIN_VALUE && prevQueueKey != takeoffKey) {
                removeFromQueue(state, prevQueueKey, botId, nowTick);
            }

            TakeoffQueue queue = state.queues.get(takeoffKey);
            if (queue == null) {
                queue = new TakeoffQueue();
                state.queues.put(takeoffKey, queue);
            }
            pruneQueue(queue, state, nowTick);

            int idx = findMemberIndex(queue, botId);
            if (idx < 0) {
                queue.members.add(new QueueMember(botId, nowTick));
                idx = queue.members.size() - 1;
                if (queue.lastAdvanceTick == Long.MIN_VALUE) {
                    queue.lastAdvanceTick = nowTick;
                }
            } else {
                queue.members.get(idx).lastSeenTick = nowTick;
            }
            state.botQueuedAt.put(botId, takeoffKey);

            boolean spacingReady = queue.lastDepartureTick == Long.MIN_VALUE
                    || (nowTick - queue.lastDepartureTick) >= MIN_DEPARTURE_SPACING_TICKS;
            boolean conflict = hasConflictingJump(state, botId, takeoffKey, landingKey);

            if (idx == 0 && spacingReady && !conflict && !landingOccupied) {
                return QueueDecision.PROCEED;
            }

            boolean stalled = queue.lastAdvanceTick != Long.MIN_VALUE
                    && (nowTick - queue.lastAdvanceTick) > MAX_QUEUE_STALL_TICKS;

            double[] stage = computeStagingSpot(world, takeoffKey, landingKey, botId);
            if (stage != null) {
                return new QueueDecision(false, idx, stalled, stage[0], stage[1], true);
            }
            return new QueueDecision(false, idx, stalled, 0.0D, 0.0D, false);
        }
    }

    public static void markJumpStarted(int dimensionId, int botId, long takeoffKey, long landingKey, long nowTick) {
        DimensionParkourState state = DIMENSIONS.computeIfAbsent(dimensionId, k -> new DimensionParkourState());
        synchronized (state) {
            pruneExpiredJumpsAndQueues(state, nowTick);
            state.activeJumps.put(botId, new ActiveJump(botId, takeoffKey, landingKey, nowTick + ACTIVE_JUMP_TTL_TICKS));
            TakeoffQueue queue = state.queues.get(takeoffKey);
            if (queue != null) {
                queue.lastDepartureTick = nowTick;
                queue.lastAdvanceTick = nowTick;
                removeFromQueue(state, takeoffKey, botId, nowTick);
            }
        }
    }

    public static boolean isBotInActiveParkour(int dimensionId, int botId, long nowTick) {
        DimensionParkourState state = DIMENSIONS.get(dimensionId);
        if (state == null) {
            return false;
        }
        synchronized (state) {
            ActiveJump jump = state.activeJumps.get(botId);
            if (jump != null && jump.expireTick >= nowTick) {
                return true;
            }
            long qKey = state.botQueuedAt.get(botId);
            if (qKey == Long.MIN_VALUE) {
                return false;
            }
            TakeoffQueue queue = state.queues.get(qKey);
            if (queue == null) {
                state.botQueuedAt.remove(botId);
                return false;
            }
            int idx = findMemberIndex(queue, botId);
            return idx >= 0 && nowTick - queue.members.get(idx).lastSeenTick <= HEARTBEAT_TTL_TICKS;
        }
    }

    public static void release(int dimensionId, int botId) {
        DimensionParkourState state = DIMENSIONS.get(dimensionId);
        if (state == null) {
            return;
        }
        synchronized (state) {
            state.activeJumps.remove(botId);
            long qKey = state.botQueuedAt.remove(botId);
            if (qKey != Long.MIN_VALUE) {
                TakeoffQueue queue = state.queues.get(qKey);
                if (queue != null) {
                    int idx = findMemberIndex(queue, botId);
                    if (idx >= 0) {
                        queue.members.remove(idx);
                    }
                    if (queue.members.isEmpty()) {
                        state.queues.remove(qKey);
                    }
                }
            }
        }
    }

    public static int getActiveQueueCount(int dimensionId) {
        DimensionParkourState state = DIMENSIONS.get(dimensionId);
        if (state == null) {
            return 0;
        }
        synchronized (state) {
            return state.queues.size();
        }
    }

    public static void clearDimension(int dimensionId) {
        DIMENSIONS.remove(dimensionId);
    }

    public static void clearAll() {
        DIMENSIONS.clear();
    }

    private static void pruneExpiredJumpsAndQueues(DimensionParkourState state, long nowTick) {
        for (ObjectIterator<Int2ObjectMap.Entry<ActiveJump>> it = state.activeJumps.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expireTick < nowTick) {
                it.remove();
            }
        }
        if (state.queues.isEmpty()) {
            return;
        }
        for (ObjectIterator<Long2ObjectMap.Entry<TakeoffQueue>> it = state.queues.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            TakeoffQueue q = it.next().getValue();
            pruneQueue(q, state, nowTick);
            if (q.members.isEmpty()
                    && (q.lastDepartureTick == Long.MIN_VALUE
                            || nowTick - q.lastDepartureTick >= MIN_DEPARTURE_SPACING_TICKS)) {
                it.remove();
            }
        }
    }

    private static void pruneQueue(TakeoffQueue queue, DimensionParkourState state, long nowTick) {
        boolean removed = false;
        Iterator<QueueMember> it = queue.members.iterator();
        while (it.hasNext()) {
            QueueMember m = it.next();
            if (nowTick - m.lastSeenTick > HEARTBEAT_TTL_TICKS) {
                it.remove();
                state.botQueuedAt.remove(m.botId);
                removed = true;
            }
        }
        if (removed) {
            queue.lastAdvanceTick = nowTick;
        }
    }

    private static void removeFromQueue(DimensionParkourState state, long qKey, int botId, long nowTick) {
        state.botQueuedAt.remove(botId);
        TakeoffQueue queue = state.queues.get(qKey);
        if (queue == null) {
            return;
        }
        int idx = findMemberIndex(queue, botId);
        if (idx >= 0) {
            queue.members.remove(idx);
            queue.lastAdvanceTick = nowTick;
        }
        if (queue.members.isEmpty()
                && (queue.lastDepartureTick == Long.MIN_VALUE
                        || nowTick - queue.lastDepartureTick >= MIN_DEPARTURE_SPACING_TICKS)) {
            state.queues.remove(qKey);
        }
    }

    private static int findMemberIndex(TakeoffQueue queue, int botId) {
        for (int i = 0; i < queue.members.size(); i++) {
            if (queue.members.get(i).botId == botId) {
                return i;
            }
        }
        return -1;
    }

    private static boolean hasConflictingJump(DimensionParkourState state, int botId, long takeoffKey, long landingKey) {
        for (ActiveJump jump : state.activeJumps.values()) {
            if (jump.botId == botId) {
                continue;
            }
            if (jump.takeoffKey == takeoffKey
                    || jump.landingKey == landingKey
                    || jump.takeoffKey == landingKey
                    || jump.landingKey == takeoffKey) {
                return true;
            }
        }
        return false;
    }

    private static double[] computeStagingSpot(World world, long takeoffKey, long landingKey, int botId) {
        int tx = PackedPos.unpackX(takeoffKey);
        int ty = PackedPos.unpackY(takeoffKey);
        int tz = PackedPos.unpackZ(takeoffKey);
        double jdx = PackedPos.unpackX(landingKey) - tx;
        double jdz = PackedPos.unpackZ(landingKey) - tz;
        double baseAngle = Math.atan2(jdz, jdx);

        int count = STAGING_ANGLES_DEG.length;
        int baseSlot = Math.floorMod(botId, count);
        BlockPos.PooledMutableBlockPos cand = BlockPos.PooledMutableBlockPos.retain();
        BlockPos.PooledMutableBlockPos probePos = BlockPos.PooledMutableBlockPos.retain();
        try {
            for (int attempt = 0; attempt < count; attempt++) {
                int probe = (baseSlot + attempt) % count;
                double angle = baseAngle + Math.toRadians(STAGING_ANGLES_DEG[probe]);
                double radius = STAGING_RADII[probe];
                int bx = MathHelper.floor(tx + 0.5D + Math.cos(angle) * radius);
                int bz = MathHelper.floor(tz + 0.5D + Math.sin(angle) * radius);
                if (bx == tx && bz == tz) {
                    continue;
                }
                for (int dy = 0; dy >= -1; dy--) {
                    cand.setPos(bx, ty + dy, bz);
                    if (!world.isBlockLoaded(cand)) {
                        continue;
                    }
                    probePos.setPos(bx, ty + dy - 1, bz);
                    if (!CellClassifier.isSolidSupport(world, probePos)) {
                        continue;
                    }
                    if (!CellClassifier.isPassable(world, cand)) {
                        continue;
                    }
                    probePos.setPos(bx, ty + dy + 1, bz);
                    if (CellClassifier.isPassable(world, probePos)) {
                        return new double[] { bx + 0.5D, bz + 0.5D };
                    }
                }
            }
        } finally {
            cand.release();
            probePos.release();
        }
        return null;
    }
}
