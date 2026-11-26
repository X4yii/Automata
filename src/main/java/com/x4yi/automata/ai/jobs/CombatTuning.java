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
    public static final double AERIAL_COMBAT_20HZ_SQ = 1296.0D;
    public static final double AQUATIC_COMBAT_20HZ_SQ = 676.0D;
    public static final double VENGEANCE_COMBAT_20HZ_SQ = 1024.0D;

    public static final long TURN_CLAIM_TTL_TICKS = 12L;

    private CombatTuning() {}
}
