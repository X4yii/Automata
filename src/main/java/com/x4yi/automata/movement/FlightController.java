package com.x4yi.automata.movement;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.MathHelper;

import com.x4yi.automata.compat.flight.FlightProviderRegistry;
import com.x4yi.automata.compat.flight.IFlightProvider;
import com.x4yi.automata.entity.EntityAutomaton;

public final class FlightController {

    public static final long FLIGHT_COMMAND_TIMEOUT_TICKS = 35L;
    public static final double TAKEOFF_MOTION_Y = 0.42D;
    public static final float AUTO_GLIDE_MIN_FALL_DIST = 2.5F;
    public static final double AUTO_GLIDE_MAX_MOTION_Y = -0.25D;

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
        this.thrustPitchDeg = MathHelper.clamp(thrustPitchDeg, -FlightSteeringMath.MAX_STEER_PITCH_DEG, FlightSteeringMath.MAX_STEER_PITCH_DEG);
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
        FlightSteeringMath.applyHorizontalGlideThrust(bot, targetX, targetZ, speed);
    }

    public static void applyVerticalClimbAssist(EntityAutomaton bot, double targetDy) {
        FlightSteeringMath.applyVerticalClimbAssist(bot, targetDy);
    }

    public static float computeYawDeg(double dx, double dz) {
        return FlightSteeringMath.computeYawDeg(dx, dz);
    }

    public static void steerToward(EntityAutomaton bot, double targetX, double targetY, double targetZ, float maxTurnDeg) {
        FlightSteeringMath.steerToward(bot, targetX, targetY, targetZ, maxTurnDeg, 1.0F);
    }

    public static void steerToward(
            EntityAutomaton bot, double targetX, double targetY, double targetZ, float maxTurnDeg, float moveForward) {
        FlightSteeringMath.steerToward(bot, targetX, targetY, targetZ, maxTurnDeg, moveForward);
    }

    public static void steerAngles(EntityAutomaton bot, float desiredYaw, float desiredPitch, float maxTurnDeg) {
        FlightSteeringMath.steerAngles(bot, desiredYaw, desiredPitch, maxTurnDeg);
    }

    public static float computeEquilibriumPitchDeg(float moveForward) {
        return FlightSteeringMath.computeEquilibriumPitchDeg(null, moveForward);
    }

    public static float computeEquilibriumPitchDeg(@javax.annotation.Nullable EntityAutomaton bot, float moveForward) {
        return FlightSteeringMath.computeEquilibriumPitchDeg(bot, moveForward);
    }

    public static float computeTargetPitchDeg(double dy, double horizDist) {
        return FlightSteeringMath.computeTargetPitchDeg(null, dy, horizDist, 1.0F);
    }

    public static float computeTargetPitchDeg(double dy, double horizDist, float moveForward) {
        return FlightSteeringMath.computeTargetPitchDeg(null, dy, horizDist, moveForward);
    }

    public static float computeTargetPitchDeg(
            @javax.annotation.Nullable EntityAutomaton bot, double dy, double horizDist, float moveForward) {
        return FlightSteeringMath.computeTargetPitchDeg(bot, dy, horizDist, moveForward);
    }
}
