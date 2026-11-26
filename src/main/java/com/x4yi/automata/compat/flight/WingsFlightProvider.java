package com.x4yi.automata.compat.flight;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.compat.WingsCompat;
import com.x4yi.automata.entity.EntityAutomaton;

public final class WingsFlightProvider implements IFlightProvider {

    public static final WingsFlightProvider INSTANCE = new WingsFlightProvider();

    public static final float MIN_SPEED = 0.03F;
    public static final float MAX_SPEED = 0.0715F;
    public static final float Y_BOOST = 0.05F;
    public static final float GRAVITY_PER_TICK = 0.08F;
    public static final float VERTICAL_AIR_DRAG = 0.98F;
    public static final float HOVER_EQUILIBRIUM_DY = GRAVITY_PER_TICK * VERTICAL_AIR_DRAG;
    public static final float FALL_REDUCTION = 0.9F;
    public static final float PITCH_OFFSET = 30.0F;
    public static final int DEFAULT_REQUIRED_FLIGHT_SATIATION = 6;
    public static final int DEFAULT_REQUIRED_LAND_SATIATION = 2;
    public static final float DEFAULT_FLIGHT_EXHAUSTION_PER_TICK = 0.015F;
    public static final float DEFAULT_GLIDE_EXHAUSTION_PER_TICK = 0.004F;
    private static final float ELEVATION_BOOST_MIN_PITCH = 45.0F;
    private static final float ELEVATION_BOOST_MAX_PITCH = 90.0F;
    private static final double BLOCKS_PER_DURABILITY_POINT = 20.0D;
    private static final double RAD_TO_DEG = 180.0D / Math.PI;
    private static final String MOD_ID = "wings";

    private static final Map<UUID, Double> WEAR_DISTANCE_ACCUM = new ConcurrentHashMap<>();
    private static final AtomicBoolean REFLECTION_ERROR_LOGGED = new AtomicBoolean(false);

    @Nullable
    private static Class<?> itemWingsClass;
    @Nullable
    private static Field itemWingsSettingsField;
    @Nullable
    private static Method getReqFlightSatiation;
    @Nullable
    private static Method getReqLandSatiation;
    @Nullable
    private static Method getFlyingExertion;
    @Nullable
    private static Method getLandingExertion;
    private static volatile boolean reflectionInit;

    private WingsFlightProvider() {}

    @Override
    public String getId() {
        return MOD_ID;
    }

    @Override
    public boolean isAvailable() {
        return WingsCompat.isLoaded();
    }

    @Override
    public boolean isFlightItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !isAvailable()) {
            return false;
        }
        ensureReflection();
        return itemWingsClass != null && itemWingsClass.isInstance(stack.getItem());
    }

    public static boolean isDepleted(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return true;
        }
        return stack.isItemStackDamageable()
                && stack.getMaxDamage() > 1
                && stack.getItemDamage() >= stack.getMaxDamage() - 1;
    }

    @Override
    public ItemStack findUsableFlightStack(EntityAutomaton bot) {
        if (bot == null || !isAvailable()) {
            return ItemStack.EMPTY;
        }
        ItemStack fallbackDepleted = ItemStack.EMPTY;
        ItemStack chest = bot.getItemStackFromSlot(EntityEquipmentSlot.CHEST);
        if (isFlightItem(chest)) {
            if (!isDepleted(chest)) {
                return chest;
            }
            fallbackDepleted = chest;
        }
        IItemHandlerModifiable baubles = bot.getInventory().getBaublesInventory();
        for (int i = 0; i < baubles.getSlots(); i++) {
            ItemStack s = baubles.getStackInSlot(i);
            if (isFlightItem(s)) {
                if (!isDepleted(s)) {
                    return s;
                }
                if (fallbackDepleted.isEmpty()) {
                    fallbackDepleted = s;
                }
            }
        }
        return fallbackDepleted;
    }

    @Override
    public boolean canFly(EntityAutomaton bot, ItemStack stack) {
        if (bot == null || stack.isEmpty() || isDepleted(stack)) {
            return false;
        }
        ensureReflection();
        int required = resolveIntSetting(stack, getReqFlightSatiation, DEFAULT_REQUIRED_FLIGHT_SATIATION);
        return bot.getHunger() >= required;
    }

    @Override
    public boolean canSafeLand(EntityAutomaton bot, ItemStack stack) {
        if (bot == null || stack.isEmpty()) {
            return false;
        }
        ensureReflection();
        int required = resolveIntSetting(stack, getReqLandSatiation, DEFAULT_REQUIRED_LAND_SATIATION);
        return bot.getHunger() >= required;
    }

    @Override
    public void applyFlightImpulse(EntityAutomaton bot, ItemStack stack, float yawDeg, float pitchDeg, float moveForward) {
        double[] delta = computeFlightDelta(yawDeg, pitchDeg, moveForward);
        bot.motionX += delta[0];
        bot.motionY += delta[1];
        bot.motionZ += delta[2];
    }

    public static double[] computeFlightDelta(float yawDeg, float pitchDeg, float moveForward) {
        float speed = (float) MathHelper.clampedLerp(MIN_SPEED, MAX_SPEED, MathHelper.clamp(moveForward, 0.0F, 1.0F));
        float elevationBoost = transform(Math.abs(pitchDeg), ELEVATION_BOOST_MIN_PITCH, ELEVATION_BOOST_MAX_PITCH, 1.0F, 0.0F);
        float pitch = -(float) Math.toRadians(pitchDeg - PITCH_OFFSET * elevationBoost);
        float yaw = -(float) Math.toRadians(yawDeg) - (float) Math.PI;
        float vxz = -MathHelper.cos(pitch);
        float vy = MathHelper.sin(pitch);
        float vz = MathHelper.cos(yaw);
        float vx = MathHelper.sin(yaw);
        return new double[] {
                vx * vxz * speed,
                vy * speed + Y_BOOST * (pitchDeg > 0.0F ? elevationBoost : 1.0D),
                vz * vxz * speed
        };
    }

    @Override
    public void applySlowDescent(EntityAutomaton bot, ItemStack stack) {
        if (bot.motionY < 0.0D) {
            bot.motionY *= FALL_REDUCTION;
        }
        bot.fallDistance = 0.0F;
    }

    @Override
    public float computeEquilibriumPitchDeg(ItemStack stack, float moveForward) {
        return computeAnalyticEquilibriumPitchDeg(moveForward);
    }

    public static float computeAnalyticEquilibriumPitchDeg(float moveForward) {
        float speed = (float) MathHelper.clampedLerp(MIN_SPEED, MAX_SPEED, MathHelper.clamp(moveForward, 0.0F, 1.0F));
        double requiredSin = (HOVER_EQUILIBRIUM_DY - Y_BOOST) / Math.max(0.001D, speed);
        float angleFromHorizontal = (float) (Math.asin(MathHelper.clamp(requiredSin, -0.95D, 0.95D)) * RAD_TO_DEG);
        return MathHelper.clamp(PITCH_OFFSET - angleFromHorizontal, -45.0F, 45.0F);
    }

    @Override
    public float getFlightExhaustionPerTick(ItemStack stack) {
        ensureReflection();
        return resolveFloatSetting(stack, getFlyingExertion, DEFAULT_FLIGHT_EXHAUSTION_PER_TICK);
    }

    @Override
    public float getGlideExhaustionPerTick(ItemStack stack) {
        ensureReflection();
        return resolveFloatSetting(stack, getLandingExertion, DEFAULT_GLIDE_EXHAUSTION_PER_TICK);
    }

    @Override
    public void tickDurabilityWear(EntityAutomaton bot, ItemStack stack, boolean activeThrust, double distanceMoved) {
        if (!activeThrust || distanceMoved <= 0.0D || !stack.isItemStackDamageable() || stack.getMaxDamage() <= 1) {
            return;
        }
        if (stack.getItemDamage() >= stack.getMaxDamage() - 1) {
            return;
        }
        UUID botId = bot.getUniqueID();
        double accum = WEAR_DISTANCE_ACCUM.getOrDefault(botId, 0.0D) + distanceMoved;
        if (accum >= BLOCKS_PER_DURABILITY_POINT) {
            int points = (int) (accum / BLOCKS_PER_DURABILITY_POINT);
            accum -= points * BLOCKS_PER_DURABILITY_POINT;
            int apply = Math.min(points, (stack.getMaxDamage() - 1) - stack.getItemDamage());
            if (apply > 0) {
                stack.attemptDamageItem(apply, bot.getRNG(), null);
                if (stack.getItemDamage() >= stack.getMaxDamage()) {
                    stack.setItemDamage(stack.getMaxDamage() - 1);
                }
            }
        }
        WEAR_DISTANCE_ACCUM.put(botId, accum);
    }

    @Override
    public void onEntityRemoved(EntityAutomaton bot) {
        if (bot != null) {
            WEAR_DISTANCE_ACCUM.remove(bot.getUniqueID());
        }
    }

    public static void clearCaches() {
        WEAR_DISTANCE_ACCUM.clear();
    }

    @Nullable
    private static Object resolveSettings(ItemStack stack) {
        if (itemWingsClass == null || itemWingsSettingsField == null || !itemWingsClass.isInstance(stack.getItem())) {
            return null;
        }
        try {
            return itemWingsSettingsField.get(stack.getItem());
        } catch (Throwable t) {
            logReflectionErrorOnce(t);
            return null;
        }
    }

    private static int resolveIntSetting(ItemStack stack, @Nullable Method getter, int fallback) {
        Object settings = getter == null ? null : resolveSettings(stack);
        if (settings == null) {
            return fallback;
        }
        try {
            return getter.invoke(settings) instanceof Number n ? n.intValue() : fallback;
        } catch (Throwable t) {
            logReflectionErrorOnce(t);
            return fallback;
        }
    }

    private static float resolveFloatSetting(ItemStack stack, @Nullable Method getter, float fallback) {
        Object settings = getter == null ? null : resolveSettings(stack);
        if (settings == null) {
            return fallback;
        }
        try {
            return getter.invoke(settings) instanceof Number n ? Math.max(0.0F, n.floatValue()) : fallback;
        } catch (Throwable t) {
            logReflectionErrorOnce(t);
            return fallback;
        }
    }

    private static void ensureReflection() {
        if (!reflectionInit) {
            initReflectionSync();
        }
    }

    private static synchronized void initReflectionSync() {
        if (reflectionInit) {
            return;
        }
        if (WingsCompat.isLoaded()) {
            try {
                itemWingsClass = Class.forName("me.paulf.wings.server.item.ItemWings");
            } catch (Throwable t) {
                logReflectionErrorOnce(t);
                itemWingsClass = null;
            }
            if (itemWingsClass != null) {
                try {
                    Field settingsFld = itemWingsClass.getDeclaredField("settings");
                    settingsFld.setAccessible(true);
                    Class<?> settingsCls = Class.forName("me.paulf.wings.server.item.WingSettings");
                    itemWingsSettingsField = settingsFld;
                    getReqFlightSatiation = settingsCls.getMethod("getRequiredFlightSatiation");
                    getReqLandSatiation = settingsCls.getMethod("getRequiredLandSatiation");
                    getFlyingExertion = settingsCls.getMethod("getFlyingExertion");
                    getLandingExertion = settingsCls.getMethod("getLandingExertion");
                } catch (Throwable t) {
                    logReflectionErrorOnce(t);
                    itemWingsSettingsField = null;
                    getReqFlightSatiation = null;
                    getReqLandSatiation = null;
                    getFlyingExertion = null;
                    getLandingExertion = null;
                }
            }
        }
        reflectionInit = true;
    }

    private static void logReflectionErrorOnce(Throwable t) {
        if (REFLECTION_ERROR_LOGGED.compareAndSet(false, true)) {
            AutomataMod.LOGGER.warn("WingsFlightProvider reflection fallback activated: {}", t.toString());
        }
    }

    private static float transform(float value, float domainMin, float domainMax, float rangeMin, float rangeMax) {
        float t = MathHelper.clamp((value - domainMin) / (domainMax - domainMin), 0.0F, 1.0F);
        return rangeMin + t * (rangeMax - rangeMin);
    }
}
