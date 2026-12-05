package com.x4yi.automata.ai.jobs;

public final class CombatTuning {

    public static final float LOW_HEALTH_RETREAT_RATIO = 0.20F;
    public static final float AQUATIC_LOW_HEALTH_RETREAT_RATIO = 0.25F;
    public static final float SURVIVAL_LOW_HEALTH_RATIO = 0.35F;
    public static final float CONSUMABLE_HEAL_RATIO = 0.55F;

    public static final double ATTACK_RANGE_SQ = 9.0D;
    public static final double LEASH_HYSTERESIS_BLOCKS = 4.0D;
    public static final double BOW_MAX_RANGE_SQ = 4096.0D;
    public static final double BOW_MAX_VERTICAL_RANGE = 72.0D;
    public static final double CLOSE_COMBAT_20HZ_SQ = 196.0D;
    public static final double DIRECT_MELEE_ENGAGE_MAX_SQ = 25.0D;
    public static final double DIRECT_MELEE_CHASE_MAX_SQ = 36.0D;
    public static final double DIRECT_MELEE_MAX_DY = 1.5D;
    public static final double AERIAL_COMBAT_20HZ_SQ = 1296.0D;
    public static final double AQUATIC_COMBAT_20HZ_SQ = 676.0D;
    public static final double VENGEANCE_COMBAT_20HZ_SQ = 1024.0D;
    public static final double DEFAULT_FLIGHT_PATH_DIST_SQ = 100.0D;
    public static final double GROUND_COMBAT_FLIGHT_PATH_DIST_SQ = 400.0D;
    public static final int FLIGHT_PATH_MIN_DY = 4;
    public static final int TARGET_GROUNDED_HYSTERESIS_TICKS = 10;

    public static final long TURN_CLAIM_TTL_TICKS = 12L;
    public static final double AERIAL_TURN_CLAIM_MAX_DIST_SQ = 49.0D;
    public static final double AERIAL_MELEE_LOW_FLOOR_CLEARANCE = 0.65D;

    public static final double DOMAIN_HYSTERESIS_BONUS = 10.0D;
    public static final double DOMAIN_CRITICAL_OVERRIDE_SCORE = 90.0D;
    public static final long DOMAIN_TACTIC_COMMIT_TICKS = 15L;
    public static final double TACTIC_SCORE_EMERGENCY_LAND = 100.0D;
    public static final double TACTIC_SCORE_AERIAL_RETREAT = 90.0D;
    public static final double TACTIC_SCORE_AERIAL_RETREAT_CORNERED_BONUS = 5.0D;
    public static final double TACTIC_SCORE_AIR_DOGFIGHT = 80.0D;
    public static final double TACTIC_SCORE_TACTICAL_LAND = 65.0D;
    public static final double TACTIC_SCORE_GROUND_BASE = 45.0D;
    public static final double TACTIC_SCORE_GROUND_FALLBACK = 5.0D;
    public static final double TACTIC_SCORE_OVERWATCH_MAX = 78.0D;

    public static final float OVERWATCH_MIN_HUNGER = 10.0F;
    public static final double OVERWATCH_ENEMY_WEIGHT = 8.0D;
    public static final int OVERWATCH_ENEMY_CAP = 5;
    public static final double OVERWATCH_ALLY_CROWD_WEIGHT = 6.0D;
    public static final int OVERWATCH_ALLY_CROWD_CAP = 4;
    public static final double OVERWATCH_OBSTRUCTED_BONUS = 24.0D;
    public static final double OVERWATCH_CLOSE_PRESSURE_WEIGHT = 26.0D;
    public static final double OVERWATCH_CLOSE_RANGE_START_SQ = 100.0D;
    public static final double OVERWATCH_CLOSE_RANGE_SPAN_SQ = 75.0D;
    public static final double OVERWATCH_CORNERED_BONUS = 22.0D;
    public static final double OVERWATCH_MIXED_SQUAD_BONUS = 10.0D;

    public static final double AERIAL_TARGET_WING_BOT_MULT = 0.55D;
    public static final double GROUND_MELEE_COVERED_FLYER_PENALTY = 4.5D;
    public static final double GROUND_MELEE_UNREACHABLE_FLYER_DY = 3.5D;

    private CombatTuning() {}
}
