package com.x4yi.automata.ai.jobs;

import net.minecraft.entity.EntityLivingBase;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.entity.EntityAutomaton;

final class AerialFormationCoordinator {

    static final int SLOT_X = 0;
    static final int SLOT_Y = 1;
    static final int SLOT_Z = 2;
    static final int SLOT_AZIMUTH = 3;

    static final double MELEE_ALTITUDE_BAND_STEP = 1.0D;
    static final int MELEE_ALTITUDE_BANDS = 3;
    static final double RANGED_ALTITUDE_BASE = 3.0D;
    static final double RANGED_ALTITUDE_BAND_STEP = 1.2D;
    static final double SOLO_ORBIT_STEP_RAD = 0.45D;
    static final double RANGED_ORBIT_STEP_RAD = 0.28D;
    static final double SQUAD_ORBIT_ANGULAR_SPEED_RAD = 0.035D;
    static final double MAX_ORBIT_TANGENTIAL_SPEED = 0.22D;
    static final double KITE_CLIMB_BONUS = 2.0D;
    static final double ALLY_SEPARATION_SCALE = 2.4D;
    static final double MAX_ALLY_SEPARATION_OFFSET = 2.0D;
    static final double MELEE_LEAD_SCALE = 0.65D;
    static final double RANGED_LEAD_SCALE = 0.45D;
    private static final double MIN_AZIMUTH_HORIZ_DIST = 0.05D;
    private static final double FALLBACK_ANGLE_SEED = 1.1D;

    private AerialFormationCoordinator() {}

    static double computeClampedOrbitAngularSpeed(double orbitRadius) {
        return Math.min(SQUAD_ORBIT_ANGULAR_SPEED_RAD, MAX_ORBIT_TANGENTIAL_SPEED / Math.max(4.0D, orbitRadius));
    }

    static void clampSeparationOffset(double[] sepOut, double scale, double maxMagnitude) {
        double sx = sepOut[0] * scale;
        double sy = sepOut[1] * scale;
        double sz = sepOut[2] * scale;
        double lenSq = sx * sx + sy * sy + sz * sz;
        if (lenSq > maxMagnitude * maxMagnitude) {
            double factor = maxMagnitude / Math.sqrt(lenSq);
            sx *= factor;
            sy *= factor;
            sz *= factor;
        }
        sepOut[0] = sx;
        sepOut[1] = sy;
        sepOut[2] = sz;
    }

    static void computeMeleeSlot(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            double orbitRadius,
            double baseAltitudeOffset,
            long now) {
        double[] predOut = state.aerialPredScratch;
        double[] sepOut = state.aerialSepScratch;
        int[] rankOut = state.aerialRankScratch;
        double[] slotOut = state.aerialSlotScratch;

        AerialFlightManeuvers.predictTargetPos(bot, target, MELEE_LEAD_SCALE, predOut);
        boolean coop = ctx.getTaskConfig().isSquadCooperation();
        SquadBlackboard board = ctx.getBlackboard();
        int botId = bot.getEntityId();
        int targetId = target.getEntityId();

        double dx = bot.posX - predOut[0];
        double dz = bot.posZ - predOut[2];
        double currentAzimuth = (dx * dx + dz * dz > MIN_AZIMUTH_HORIZ_DIST * MIN_AZIMUTH_HORIZ_DIST)
                ? Math.atan2(dz, dx)
                : (botId * FALLBACK_ANGLE_SEED);
        double assignedAzimuth = coop
                ? board.getAssignedFlankAngleRad(botId, targetId, com.x4yi.automata.coordination.CombatDomain.AERIAL, now)
                : Double.NaN;
        double angularSpeed = computeClampedOrbitAngularSpeed(orbitRadius);
        double azimuth = Double.isNaN(assignedAzimuth)
                ? currentAzimuth + state.strafeDir * SOLO_ORBIT_STEP_RAD
                : assignedAzimuth + (now * angularSpeed);

        int rank = 0;
        if (coop && board.getAssignedMeleeRankAndTotal(
                botId, targetId, com.x4yi.automata.coordination.CombatDomain.AERIAL, now, rankOut)) {
            rank = rankOut[0];
        }
        double altitudeBonus = baseAltitudeOffset + (rank % MELEE_ALTITUDE_BANDS) * MELEE_ALTITUDE_BAND_STEP;

        AerialFlightManeuvers.computeAllySeparation3D(
                ctx, bot, AerialFlightManeuvers.ALLY_SEPARATION_MIN_GAP, sepOut);
        clampSeparationOffset(sepOut, ALLY_SEPARATION_SCALE, MAX_ALLY_SEPARATION_OFFSET);

        double rawX = predOut[0] + Math.cos(azimuth) * orbitRadius + sepOut[0];
        double rawZ = predOut[2] + Math.sin(azimuth) * orbitRadius + sepOut[2];
        double rawY = predOut[1] + target.height + altitudeBonus + sepOut[1];
        double safeY = AerialFlightManeuvers.clampSafeAerialY(
                ctx.getWorld(), rawX, rawY, rawZ, state.aerialPosScratch);

        slotOut[SLOT_X] = rawX;
        slotOut[SLOT_Y] = safeY;
        slotOut[SLOT_Z] = rawZ;
        slotOut[SLOT_AZIMUTH] = azimuth;
    }

    static void computeRangedSlot(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            EntityLivingBase target,
            CombatJobSupport.CombatTacticsState state,
            double idealRadius,
            double minRadius,
            double maxRadius,
            boolean obstructed,
            long now) {
        double[] predOut = state.aerialPredScratch;
        double[] sepOut = state.aerialSepScratch;
        double[] slotOut = state.aerialSlotScratch;

        AerialFlightManeuvers.predictTargetPos(bot, target, RANGED_LEAD_SCALE, predOut);
        boolean coop = ctx.getTaskConfig().isSquadCooperation();
        SquadBlackboard board = ctx.getBlackboard();
        int botId = bot.getEntityId();
        int targetId = target.getEntityId();

        double dx = bot.posX - predOut[0];
        double dz = bot.posZ - predOut[2];
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        double currentAzimuth = horizDist > MIN_AZIMUTH_HORIZ_DIST
                ? Math.atan2(dz, dx)
                : (botId * FALLBACK_ANGLE_SEED);
        double assignedAzimuth = coop ? board.getAssignedRangedAngleRad(botId, targetId, now) : Double.NaN;

        boolean kiting = horizDist < minRadius;
        double desiredRadius = kiting
                ? idealRadius
                : (horizDist > maxRadius ? idealRadius : Math.max(minRadius, Math.min(maxRadius, horizDist)));

        double angularSpeed = computeClampedOrbitAngularSpeed(desiredRadius);
        double azimuth;
        if (obstructed) {
            azimuth = currentAzimuth + state.strafeDir * SOLO_ORBIT_STEP_RAD;
        } else if (!Double.isNaN(assignedAzimuth)) {
            azimuth = assignedAzimuth + (now * angularSpeed);
        } else {
            azimuth = currentAzimuth + state.strafeDir * RANGED_ORBIT_STEP_RAD;
        }

        double altitudeBonus = RANGED_ALTITUDE_BASE
                + ((botId & 1) * RANGED_ALTITUDE_BAND_STEP)
                + (kiting ? KITE_CLIMB_BONUS : 0.0D);

        AerialFlightManeuvers.computeAllySeparation3D(
                ctx, bot, AerialFlightManeuvers.ALLY_SEPARATION_MIN_GAP, sepOut);
        clampSeparationOffset(sepOut, ALLY_SEPARATION_SCALE, MAX_ALLY_SEPARATION_OFFSET);

        double rawX = predOut[0] + Math.cos(azimuth) * desiredRadius + sepOut[0];
        double rawZ = predOut[2] + Math.sin(azimuth) * desiredRadius + sepOut[2];
        double rawY = predOut[1] + target.height + altitudeBonus + sepOut[1];
        double safeY = AerialFlightManeuvers.clampSafeAerialY(
                ctx.getWorld(), rawX, rawY, rawZ, state.aerialPosScratch);

        slotOut[SLOT_X] = rawX;
        slotOut[SLOT_Y] = safeY;
        slotOut[SLOT_Z] = rawZ;
        slotOut[SLOT_AZIMUTH] = azimuth;
    }
}
