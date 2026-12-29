package com.x4yi.automata.ai;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import javax.annotation.Nullable;

import com.x4yi.automata.config.AutomataConfig;

public final class UtilityBrainArbiter {

    public enum BrainBehavior {
        SURVIVAL,
        SELF_DEFENSE,
        LOGISTICS,
        SEEK_LOOT,
        ACTIVE_JOB
    }

    public record UtilityState(
            boolean inHazardOrExplosive,
            boolean lowHealthNeedsSurvival,
            boolean allyNeedsRevive,
            boolean hasThreatOrRevenge,
            boolean safeLootAvailable,
            boolean logisticsReady,
            float inventoryOccupancy,
            boolean hasActiveCommittedJob,
            boolean urgentRestock) {

        public UtilityState(
                boolean inHazardOrExplosive,
                boolean lowHealthNeedsSurvival,
                boolean allyNeedsRevive,
                boolean hasThreatOrRevenge,
                boolean safeLootAvailable,
                boolean logisticsReady,
                float inventoryOccupancy,
                boolean hasActiveCommittedJob) {
            this(
                    inHazardOrExplosive,
                    lowHealthNeedsSurvival,
                    allyNeedsRevive,
                    hasThreatOrRevenge,
                    safeLootAvailable,
                    logisticsReady,
                    inventoryOccupancy,
                    hasActiveCommittedJob,
                    false);
        }

        public static Builder builder() {
            return new Builder();
        }

        public static final class Builder {
            private boolean inHazardOrExplosive;
            private boolean lowHealthNeedsSurvival;
            private boolean allyNeedsRevive;
            private boolean hasThreatOrRevenge;
            private boolean safeLootAvailable;
            private boolean logisticsReady;
            private float inventoryOccupancy;
            private boolean hasActiveCommittedJob;
            private boolean urgentRestock;

            public Builder inHazardOrExplosive(boolean value) {
                this.inHazardOrExplosive = value;
                return this;
            }

            public Builder lowHealthNeedsSurvival(boolean value) {
                this.lowHealthNeedsSurvival = value;
                return this;
            }

            public Builder allyNeedsRevive(boolean value) {
                this.allyNeedsRevive = value;
                return this;
            }

            public Builder hasThreatOrRevenge(boolean value) {
                this.hasThreatOrRevenge = value;
                return this;
            }

            public Builder safeLootAvailable(boolean value) {
                this.safeLootAvailable = value;
                return this;
            }

            public Builder logisticsReady(boolean value) {
                this.logisticsReady = value;
                return this;
            }

            public Builder inventoryOccupancy(float value) {
                this.inventoryOccupancy = value;
                return this;
            }

            public Builder hasActiveCommittedJob(boolean value) {
                this.hasActiveCommittedJob = value;
                return this;
            }

            public Builder urgentRestock(boolean value) {
                this.urgentRestock = value;
                return this;
            }

            public UtilityState build() {
                return new UtilityState(
                        inHazardOrExplosive,
                        lowHealthNeedsSurvival,
                        allyNeedsRevive,
                        hasThreatOrRevenge,
                        safeLootAvailable,
                        logisticsReady,
                        inventoryOccupancy,
                        hasActiveCommittedJob,
                        urgentRestock);
            }
        }
    }

    private static final UtilityArbiter<BrainBehavior, UtilityState> ARBITER;

    static {
        Map<BrainBehavior, ToDoubleFunction<UtilityState>> scorers = new EnumMap<>(BrainBehavior.class);
        scorers.put(BrainBehavior.SURVIVAL, UtilityBrainArbiter::scoreSurvival);
        scorers.put(BrainBehavior.SELF_DEFENSE, state -> state.hasThreatOrRevenge() ? AutomataConfig.arbiterSelfDefenseWeight : 0.0D);
        scorers.put(BrainBehavior.LOGISTICS, state -> {
            if (!state.logisticsReady()) {
                return 0.0D;
            }
            float occ = Float.isFinite(state.inventoryOccupancy())
                    ? Math.max(0.0F, Math.min(1.0F, state.inventoryOccupancy()))
                    : 0.0F;
            double baseScore = AutomataConfig.arbiterLogisticsBaseWeight
                    + AutomataConfig.arbiterLogisticsOccupancyScale * occ;
            if (state.hasThreatOrRevenge()) {
                return Math.min(baseScore, Math.max(0.0D, AutomataConfig.arbiterSelfDefenseWeight - 0.10D));
            }
            if (occ >= 0.85F) {
                return Math.max(0.78D, baseScore);
            }
            return state.urgentRestock() ? Math.max(0.80D, baseScore) : baseScore;
        });
        scorers.put(BrainBehavior.SEEK_LOOT, UtilityBrainArbiter::scoreSeekLoot);
        scorers.put(BrainBehavior.ACTIVE_JOB, state -> state.hasActiveCommittedJob()
                ? AutomataConfig.arbiterActiveJobCommittedWeight
                : AutomataConfig.arbiterActiveJobBaseWeight);
        ARBITER = new UtilityArbiter<>(BrainBehavior.class, scorers);
    }

    private UtilityBrainArbiter() {}

    public static BrainBehavior selectBestBehavior(
            UtilityState state,
            @Nullable BrainBehavior currentBehavior) {
        double criticalThreshold = Math.min(
                AutomataConfig.arbiterSurvivalHazardWeight,
                Math.min(AutomataConfig.arbiterSurvivalLowHealthWeight, AutomataConfig.arbiterSurvivalReviveWeight));
        return ARBITER.selectBest(
                state,
                currentBehavior,
                AutomataConfig.arbiterHysteresisBonus,
                criticalThreshold,
                BrainBehavior.ACTIVE_JOB);
    }

    public static float scoreBehavior(BrainBehavior behavior, UtilityState state) {
        return (float) ARBITER.score(behavior, state);
    }

    private static double scoreSurvival(UtilityState state) {
        if (state.inHazardOrExplosive()) {
            return AutomataConfig.arbiterSurvivalHazardWeight;
        }
        if (state.lowHealthNeedsSurvival()) {
            return AutomataConfig.arbiterSurvivalLowHealthWeight;
        }
        if (state.allyNeedsRevive()) {
            return AutomataConfig.arbiterSurvivalReviveWeight;
        }
        return 0.0D;
    }

    private static double scoreSeekLoot(UtilityState state) {
        if (!state.safeLootAvailable()) {
            return 0.0D;
        }
        return state.hasActiveCommittedJob()
                ? AutomataConfig.arbiterSeekLootCommittedWeight
                : AutomataConfig.arbiterSeekLootIdleWeight;
    }
}

