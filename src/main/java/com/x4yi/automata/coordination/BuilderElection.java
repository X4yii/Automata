package com.x4yi.automata.coordination;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

import net.minecraft.util.math.BlockPos;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.navigation.PackedPos;

public final class BuilderElection {

    public enum Role {
        BUILDER,
        FOLLOWER,
        UNAVAILABLE
    }

    public record Candidate(
            int botEntityId,
            int scaffoldBlocks,
            boolean available,
            double distToFrontier,
            boolean inCombatOrWeak) {}

    public record ElectionResult(Role role, int builderEntityId, int followerCount) {}

    private static final long CANDIDATE_TTL_TICKS = 45L;
    private static final int FRONTIER_XZ_SHIFT = 3;
    private static final int FRONTIER_Y_SHIFT = 2;

    private static final class CandidateState {
        Candidate candidate;
        long expiresAtTick;

        CandidateState(Candidate candidate, long expiresAtTick) {
            this.candidate = candidate;
            this.expiresAtTick = expiresAtTick;
        }
    }

    private static final class FrontierState {
        final Int2ObjectOpenHashMap<CandidateState> candidates = new Int2ObjectOpenHashMap<>();
        int currentBuilderId = -1;
        double currentBuilderScore = Double.NEGATIVE_INFINITY;
        long electionExpiresAtTick = Long.MIN_VALUE;
    }

    private final Long2ObjectOpenHashMap<FrontierState> frontiers = new Long2ObjectOpenHashMap<>();

    public static long frontierKey(BlockPos pos) {
        return frontierKey(pos, true);
    }

    public static long frontierKey(BlockPos pos, boolean requireBlocks) {
        if (pos == null) {
            return requireBlocks ? 1L : 0L;
        }
        long base = PackedPos.pack(
                pos.getX() >> FRONTIER_XZ_SHIFT,
                (pos.getY() >> FRONTIER_Y_SHIFT) & 255,
                pos.getZ() >> FRONTIER_XZ_SHIFT);
        return (base << 1) | (requireBlocks ? 1L : 0L);
    }

    public static double computeScore(Candidate c, boolean requireBlocks) {
        if (c == null) {
            return Double.NEGATIVE_INFINITY;
        }
        if (requireBlocks && c.scaffoldBlocks() <= 0) {
            return Double.NEGATIVE_INFINITY;
        }
        double score = c.scaffoldBlocks() * AutomataConfig.builderWeightBlocks;
        if (c.available()) {
            score += AutomataConfig.builderWeightAvailability;
        }
        score -= Math.max(0.0D, c.distToFrontier()) * AutomataConfig.builderWeightDistance;
        if (c.inCombatOrWeak()) {
            score -= AutomataConfig.builderWeightCombatPenalty;
        }
        return score;
    }

    public synchronized ElectionResult poll(
            long frontierKey,
            Candidate self,
            boolean requireBlocks,
            long nowTick) {
        FrontierState state = frontiers.get(frontierKey);
        if (state == null) {
            state = new FrontierState();
            frontiers.put(frontierKey, state);
        }

        state.candidates.put(self.botEntityId(), new CandidateState(self, nowTick + CANDIDATE_TTL_TICKS));
        pruneCandidates(state, nowTick);

        int bestId = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        double currentRefreshedScore = Double.NEGATIVE_INFINITY;
        boolean currentStillPresent = false;

        for (ObjectIterator<Int2ObjectMap.Entry<CandidateState>> it = state.candidates.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            Candidate cand = it.next().getValue().candidate;
            double score = computeScore(cand, requireBlocks);
            if (cand.botEntityId() == state.currentBuilderId && score > Double.NEGATIVE_INFINITY) {
                currentStillPresent = true;
                currentRefreshedScore = score;
            }
            if (score > bestScore || (score == bestScore && score > Double.NEGATIVE_INFINITY && (bestId < 0 || cand.botEntityId() < bestId))) {
                bestScore = score;
                bestId = cand.botEntityId();
            }
        }

        if (bestId < 0) {
            state.currentBuilderId = -1;
            state.currentBuilderScore = Double.NEGATIVE_INFINITY;
            state.electionExpiresAtTick = Long.MIN_VALUE;
            return new ElectionResult(Role.UNAVAILABLE, -1, Math.max(0, state.candidates.size() - 1));
        }

        boolean keepCurrent = currentStillPresent
                && state.electionExpiresAtTick > nowTick
                && (bestId == state.currentBuilderId
                        || bestScore < currentRefreshedScore + AutomataConfig.builderSwitchMargin);

        if (keepCurrent) {
            state.currentBuilderScore = currentRefreshedScore;
            if (self.botEntityId() == state.currentBuilderId) {
                state.electionExpiresAtTick = nowTick + Math.max(20, AutomataConfig.builderTimeoutTicks);
            }
        } else {
            state.currentBuilderId = bestId;
            state.currentBuilderScore = bestScore;
            state.electionExpiresAtTick = nowTick + Math.max(20, AutomataConfig.builderTimeoutTicks);
        }

        int followers = Math.max(0, state.candidates.size() - 1);
        Role role = self.botEntityId() == state.currentBuilderId ? Role.BUILDER : Role.FOLLOWER;
        return new ElectionResult(role, state.currentBuilderId, followers);
    }

    public synchronized int countFollowers(long frontierKey, int builderId, long nowTick) {
        FrontierState state = frontiers.get(frontierKey);
        if (state == null) {
            return 0;
        }
        pruneCandidates(state, nowTick);
        int count = 0;
        for (ObjectIterator<Int2ObjectMap.Entry<CandidateState>> it = state.candidates.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getIntKey() != builderId) {
                count++;
            }
        }
        return count;
    }

    public synchronized int getActiveBuilderId(long frontierKey, long nowTick) {
        FrontierState state = frontiers.get(frontierKey);
        if (state == null || state.electionExpiresAtTick <= nowTick) {
            return -1;
        }
        return state.currentBuilderId;
    }

    public synchronized boolean isActiveBuilder(int botEntityId, long nowTick) {
        for (ObjectIterator<Long2ObjectMap.Entry<FrontierState>> it = frontiers.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            FrontierState state = it.next().getValue();
            if (state.electionExpiresAtTick > nowTick && state.currentBuilderId == botEntityId) {
                return true;
            }
        }
        return false;
    }

    public synchronized void purgeBot(int botEntityId) {
        for (ObjectIterator<Long2ObjectMap.Entry<FrontierState>> it = frontiers.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            FrontierState state = it.next().getValue();
            state.candidates.remove(botEntityId);
            if (state.currentBuilderId == botEntityId) {
                state.currentBuilderId = -1;
                state.currentBuilderScore = Double.NEGATIVE_INFINITY;
                state.electionExpiresAtTick = Long.MIN_VALUE;
            }
            if (state.candidates.isEmpty()) {
                it.remove();
            }
        }
    }

    public synchronized void pruneExpired(long nowTick) {
        for (ObjectIterator<Long2ObjectMap.Entry<FrontierState>> it = frontiers.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            FrontierState state = it.next().getValue();
            pruneCandidates(state, nowTick);
            if (state.electionExpiresAtTick <= nowTick) {
                state.currentBuilderId = -1;
                state.currentBuilderScore = Double.NEGATIVE_INFINITY;
            }
            if (state.candidates.isEmpty()) {
                it.remove();
            }
        }
    }

    private static void pruneCandidates(FrontierState state, long nowTick) {
        for (ObjectIterator<Int2ObjectMap.Entry<CandidateState>> it = state.candidates.int2ObjectEntrySet().fastIterator(); it.hasNext();) {
            if (it.next().getValue().expiresAtTick <= nowTick) {
                it.remove();
            }
        }
    }
}
