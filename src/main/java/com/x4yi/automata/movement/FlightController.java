package com.x4yi.automata.movement;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.compat.flight.IFlightProvider;
import com.x4yi.automata.entity.EntityAutomaton;

public final class FlightController {

    public static final long FLIGHT_COMMAND_TIMEOUT_TICKS = 15L;
    public static final double TAKEOFF_MOTION_Y = 0.42D;
    public static final float AUTO_GLIDE_MIN_FALL_DIST = 2.5F;
    public static final double AUTO_GLIDE_MAX_MOTION_Y = -0.25D;

    private static final float MAX_STEER_PITCH_DEG = 80.0F;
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
    private static final String NBT_FLIGHT_ACTIVE = "FlightActive";
    private static final String NBT_GLIDE_ARMED = "FlightGlideArmed";

    private boolean flying;
    private boolean glideDescentArmed;
    private boolean thrustDirectionOverride;
    private float thrustYawDeg;
    private float thrustPitchDeg;
    private float desiredMoveForward = 1.0F;
    private long lastFlightCommandTick = Long.MIN_VALUE;

    public boolean isFlying() {
        return flying;
    }

    public boolean isGlideDescentArmed() {
        return glideDescentArmed;
    }

    public boolean isFlightOrGlideActive() {
        return flying || glideDescentArmed;
    }

    public boolean isEffectivelyAirborne(EntityAutomaton bot) {
        if (bot.isInWater() || bot.isInLava() || bot.isOnLadder() || bot.isRiding() || bot.onGround) {
            return false;
        }
        return flying || glideDescentArmed || bot.fallDistance >= AUTO_GLIDE_MIN_FALL_DIST;
    }

    public boolean isThrustDirectionOverride() {
        return thrustDirectionOverride;
    }

    public float getThrustYawDeg() {
        return thrustYawDeg;
    }

    public void setFlying(boolean flying) {
        if (this.flying && !flying) {
            glideDescentArmed = true;
        }
        this.flying = flying;
        this.thrustDirectionOverride = false;
        if (flying) {
            glideDescentArmed = true;
        } else {
            lastFlightCommandTick = Long.MIN_VALUE;
        }
    }

    public void armGlideDescent() {
        this.flying = false;
        this.glideDescentArmed = true;
        this.thrustDirectionOverride = false;
        this.lastFlightCommandTick = Long.MIN_VALUE;
    }

    public void resetAll() {
        this.flying = false;
        this.glideDescentArmed = false;
        this.thrustDirectionOverride = false;
        this.lastFlightCommandTick = Long.MIN_VALUE;
    }

    public void writeToNBT(NBTTagCompound compound) {
        compound.setBoolean(NBT_FLIGHT_ACTIVE, flying);
        compound.setBoolean(NBT_GLIDE_ARMED, glideDescentArmed);
    }

    public void readFromNBT(NBTTagCompound compound) {
        boolean wasActive = compound.getBoolean(NBT_FLIGHT_ACTIVE);
        this.flying = false;
        this.glideDescentArmed = compound.getBoolean(NBT_GLIDE_ARMED) || wasActive;
        this.thrustDirectionOverride = false;
        this.lastFlightCommandTick = Long.MIN_VALUE;
    }

    public void commandFlight(long worldTime, boolean active, float moveForward) {
        this.desiredMoveForward = MathHelper.clamp(moveForward, 0.0F, 1.0F);
        this.thrustDirectionOverride = false;
        if (active) {
            this.flying = true;
            this.glideDescentArmed = true;
            this.lastFlightCommandTick = worldTime;
        } else {
            setFlying(false);
        }
    }

    public void commandHoverFlight(long worldTime, float thrustYawDeg, float thrustPitchDeg, float moveForward) {
        this.desiredMoveForward = MathHelper.clamp(moveForward, 0.0F, 1.0F);
        this.flying = true;
        this.glideDescentArmed = true;
        this.thrustDirectionOverride = true;
        this.thrustYawDeg = thrustYawDeg;
        this.thrustPitchDeg = MathHelper.clamp(thrustPitchDeg, -MAX_STEER_PITCH_DEG, MAX_STEER_PITCH_DEG);
        this.lastFlightCommandTick = worldTime;
    }

    public boolean isFlightTimedOut(long worldTime) {
        return flying && (lastFlightCommandTick == Long.MIN_VALUE
                || worldTime < lastFlightCommandTick
                || (worldTime - lastFlightCommandTick) > FLIGHT_COMMAND_TIMEOUT_TICKS);
    }

    public void setDesiredMoveForward(float moveForward) {
        this.desiredMoveForward = MathHelper.clamp(moveForward, 0.0F, 1.0F);
    }

    public void syncEquippedFlightStack(EntityAutomaton bot) {
        if (!FlightProviderRegistry.hasAnyProvider()) {
            return;
        }
        FlightProviderRegistry.ActiveFlight active = FlightProviderRegistry.findActiveFlight(bot);
        bot.setEquippedFlightStack(active != null ? active.stack() : ItemStack.EMPTY);
    }

    public void tickServer(EntityAutomaton bot) {
        if (!FlightProviderRegistry.hasAnyProvider()) {
            return;
        }
        FlightProviderRegistry.ActiveFlight active = FlightProviderRegistry.findActiveFlight(bot);
        bot.setEquippedFlightStack(active != null ? active.stack() : ItemStack.EMPTY);
        if (active == null
                || bot.isDead
                || bot.isDowned()
                || bot.isInWater()
                || bot.isInLava()
                || bot.isRiding()) {
            resetAll();
            bot.setFlightActive(false);
            bot.setHoverFlightActive(false);
            return;
        }

        IFlightProvider provider = active.provider();
        ItemStack flightStack = active.stack();
        if (bot.onGround && !flying) {
            glideDescentArmed = false;
            thrustDirectionOverride = false;
        }
        long worldTime = bot.world != null ? bot.world.getTotalWorldTime() : 0L;
        if (isFlightTimedOut(worldTime)) {
            setFlying(false);
        }
        boolean canFly = provider.canFly(bot, flightStack);
        if (flying && !canFly) {
            setFlying(false);
        }
        boolean canLand = provider.canSafeLand(bot, flightStack);
        if (!flying
                && !glideDescentArmed
                && !bot.onGround
                && canLand
                && bot.fallDistance >= AUTO_GLIDE_MIN_FALL_DIST
                && bot.motionY <= AUTO_GLIDE_MAX_MOTION_Y) {
            glideDescentArmed = true;
        }

        bot.setFlightActive(flying);
        bot.setHoverFlightActive(flying && thrustDirectionOverride);

        if (flying) {
            if (bot.onGround) {
                bot.motionY = Math.max(bot.motionY, TAKEOFF_MOTION_Y);
                bot.onGround = false;
                bot.isAirBorne = true;
            }
            boolean suspendHoverThrust = thrustDirectionOverride
                    && (bot.hasNoGravity() || bot.isPotionActive(net.minecraft.init.MobEffects.LEVITATION));
            if (!suspendHoverThrust) {
                float flyYaw = thrustDirectionOverride ? thrustYawDeg : bot.rotationYaw;
                float flyPitch = thrustDirectionOverride ? thrustPitchDeg : bot.rotationPitch;
                provider.applyFlightImpulse(bot, flightStack, flyYaw, flyPitch, desiredMoveForward);
            }
            bot.addExhaustion(provider.getFlightExhaustionPerTick(flightStack));
            double actualDx = bot.posX - bot.prevPosX;
            double actualDy = bot.posY - bot.prevPosY;
            double actualDz = bot.posZ - bot.prevPosZ;
            double moved = Math.min(1.5D, Math.sqrt(actualDx * actualDx + actualDy * actualDy + actualDz * actualDz));
            provider.tickDurabilityWear(bot, flightStack, true, moved);
        }

        if ((flying || glideDescentArmed) && canLand && !bot.onGround) {
            if (!flying) {
                if (bot.motionY < 0.0D) {
                    bot.addExhaustion(provider.getGlideExhaustionPerTick(flightStack));
                }
                provider.applySlowDescent(bot, flightStack);
            } else {
                bot.fallDistance = 0.0F;
            }
        }
    }

    public static void applyHorizontalGlideThrust(EntityAutomaton bot, double targetX, double targetZ, double speed) {
        double dx = targetX - bot.posX;
        double dz = targetZ - bot.posZ;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > MIN_THRUST_HORIZONTAL_LEN) {
            bot.motionX += (dx / len) * speed;
            bot.motionZ += (dz / len) * speed;
        }
    }

    public static void applyVerticalClimbAssist(EntityAutomaton bot, double targetDy) {
        if (targetDy <= CLIMB_ASSIST_MIN_DY || bot.motionY >= MAX_CLIMB_ASSIST_MOTION_Y) {
            return;
        }
        double boost = Math.min(CLIMB_ASSIST_MAX_IMPULSE, (targetDy - CLIMB_ASSIST_MIN_DY) * CLIMB_ASSIST_SLOPE);
        bot.motionY = Math.min(MAX_CLIMB_ASSIST_MOTION_Y, bot.motionY + boost);
    }

    public static float computeYawDeg(double dx, double dz) {
        return (float) (Math.atan2(dz, dx) * RAD_TO_DEG) - 90.0F;
    }

    public static void steerToward(EntityAutomaton bot, double targetX, double targetY, double targetZ, float maxTurnDeg) {
        steerToward(bot, targetX, targetY, targetZ, maxTurnDeg, 1.0F);
    }

    public static void steerToward(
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

    public static void steerAngles(EntityAutomaton bot, float desiredYaw, float desiredPitch, float maxTurnDeg) {
        bot.rotationYaw = approachAngle(bot.rotationYaw, desiredYaw, maxTurnDeg);
        bot.rotationYawHead = bot.rotationYaw;
        bot.rotationPitch = MathHelper.clamp(
                approachAngle(bot.rotationPitch, desiredPitch, maxTurnDeg),
                -MAX_STEER_PITCH_DEG,
                MAX_STEER_PITCH_DEG);
    }

    public static float computeEquilibriumPitchDeg(float moveForward) {
        return FlightProviderRegistry.computeEquilibriumPitchDeg(null, moveForward);
    }

    public static float computeEquilibriumPitchDeg(@javax.annotation.Nullable EntityAutomaton bot, float moveForward) {
        return FlightProviderRegistry.computeEquilibriumPitchDeg(bot, moveForward);
    }

    public static float computeTargetPitchDeg(double dy, double horizDist) {
        return computeTargetPitchDeg(null, dy, horizDist, 1.0F);
    }

    public static float computeTargetPitchDeg(double dy, double horizDist, float moveForward) {
        return computeTargetPitchDeg(null, dy, horizDist, moveForward);
    }

    public static float computeTargetPitchDeg(
            @javax.annotation.Nullable EntityAutomaton bot,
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
