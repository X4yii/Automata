package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.entity.EntityAutomaton;

final class FlightSteeringMath {

    static final float MAX_STEER_PITCH_DEG = 80.0F;
    private static final float MIN_CLIMB_PITCH_DEG = -75.0F;
    private static final float MAX_DIVE_PITCH_DEG = 75.0F;
    private static final float PITCH_BLEND_DY = 1.6F;
    private static final float DIVE_PITCH_COMPENSATION_DEG = 8.0F;
    private static final double MIN_HORIZ_DIST = 0.001D;
    private static final double MIN_THRUST_HORIZONTAL_LEN = 0.05D;
    private static final double CLIMB_ASSIST_MIN_DY = 1.5D;
    private static final double CLIMB_ASSIST_SLOPE = 0.025D;
    private static final double CLIMB_ASSIST_MAX_IMPULSE = 0.045D;
    private static final double MAX_CLIMB_ASSIST_MOTION_Y = 0.38D;
    private static final double RAD_TO_DEG = 180.0D / Math.PI;

    private FlightSteeringMath() {}

    static void applyHorizontalGlideThrust(EntityAutomaton bot, double targetX, double targetZ, double speed) {
        double dx = targetX - bot.posX;
        double dz = targetZ - bot.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > MIN_THRUST_HORIZONTAL_LEN) {
            bot.motionX += (dx / len) * speed;
            bot.motionZ += (dz / len) * speed;
        }
    }

    static void applyVerticalClimbAssist(EntityAutomaton bot, double targetDy) {
        if (targetDy <= CLIMB_ASSIST_MIN_DY || bot.motionY >= MAX_CLIMB_ASSIST_MOTION_Y) {
            return;
        }
        double boost = Math.min(CLIMB_ASSIST_MAX_IMPULSE, (targetDy - CLIMB_ASSIST_MIN_DY) * CLIMB_ASSIST_SLOPE);
        bot.motionY = Math.min(MAX_CLIMB_ASSIST_MOTION_Y, bot.motionY + boost);
    }

    static float computeYawDeg(double dx, double dz) {
        return (float) (Math.atan2(dz, dx) * RAD_TO_DEG) - 90.0F;
    }

    static void steerToward(
            EntityAutomaton bot,
            double targetX,
            double targetY,
            double targetZ,
            float maxTurnDeg,
            float moveForward) {
        double dx = targetX - bot.posX;
        double dy = targetY - (bot.posY + bot.getEyeHeight() * 0.5D);
        double dz = targetZ - bot.posZ;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float desiredYaw = computeYawDeg(dx, dz);
        float desiredPitch = computeTargetPitchDeg(bot, dy, horiz, moveForward);
        steerAngles(bot, desiredYaw, desiredPitch, maxTurnDeg);
    }

    static void steerAngles(EntityAutomaton bot, float desiredYaw, float desiredPitch, float maxTurnDeg) {
        bot.rotationYaw = approachAngle(bot.rotationYaw, desiredYaw, maxTurnDeg);
        bot.rotationYawHead = bot.rotationYaw;
        bot.renderYawOffset = approachAngle(bot.renderYawOffset, bot.rotationYaw, maxTurnDeg);
        bot.rotationPitch = MathHelper.clamp(
                approachAngle(bot.rotationPitch, desiredPitch, maxTurnDeg),
                -MAX_STEER_PITCH_DEG,
                MAX_STEER_PITCH_DEG);
    }

    static float computeEquilibriumPitchDeg(@Nullable EntityAutomaton bot, float moveForward) {
        return FlightProviderRegistry.computeEquilibriumPitchDeg(bot, moveForward);
    }

    static float computeTargetPitchDeg(
            @Nullable EntityAutomaton bot,
            double dy,
            double horizDist,
            float moveForward) {
        float eqPitch = computeEquilibriumPitchDeg(bot, moveForward);
        float rawPitch = (float) -(Math.atan2(dy, Math.max(MIN_HORIZ_DIST, horizDist)) * RAD_TO_DEG);
        float compensation;
        if (dy >= 0.0D) {
            float t = transform((float) dy, 0.0F, PITCH_BLEND_DY, 0.0F, 1.0F);
            compensation = eqPitch * (1.0F - t);
        } else {
            float t = transform((float) (-dy), 0.0F, PITCH_BLEND_DY, 0.0F, 1.0F);
            compensation = eqPitch + (DIVE_PITCH_COMPENSATION_DEG - eqPitch) * t;
        }
        return MathHelper.clamp(rawPitch + compensation, MIN_CLIMB_PITCH_DEG, MAX_DIVE_PITCH_DEG);
    }

    private static float approachAngle(float current, float target, float maxDelta) {
        float diff = MathHelper.wrapDegrees(target - current);
        if (diff > maxDelta) {
            diff = maxDelta;
        } else if (diff < -maxDelta) {
            diff = -maxDelta;
        }
        return current + diff;
    }

    private static float transform(float value, float domainMin, float domainMax, float rangeMin, float rangeMax) {
        float t = MathHelper.clamp((value - domainMin) / (domainMax - domainMin), 0.0F, 1.0F);
        return rangeMin + t * (rangeMax - rangeMin);
    }
}
