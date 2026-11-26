package com.x4yi.automata.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.model.ModelBiped;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.IFluidBlock;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;

public final class AquaAcrobaticsCompat {

    public static final String MOD_ID = "aquaacrobatics";
    private static final float SWIM_HEAD_PITCH_RAD = -0.7853982F;
    private static final float TWO_PI = 6.2831855F;
    private static final float PI = 3.1415927F;

    private static final boolean LOADED = resolveLoaded();
    private static final AtomicBoolean LOGGED_REFLECTION_WARN = new AtomicBoolean(false);
    private static volatile boolean reflectionInit;
    @Nullable
    private static Method setSwimAnimationMethod;
    @Nullable
    private static Field slowAirReplenishField;
    @Nullable
    private static Field bubbleColumnsEnabledField;
    @Nullable
    private static Field bubbleColumnBlockField;
    @Nullable
    private static volatile Block bubbleColumnBlock;
    @Nullable
    private static IProperty<Boolean> bubbleDragProperty;

    private AquaAcrobaticsCompat() {}

    private static boolean resolveLoaded() {
        try {
            return Loader.isModLoaded(MOD_ID);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isLoaded() {
        return LOADED;
    }

    private static void logReflectionFailureOnce(String detail, Throwable cause) {
        if (LOGGED_REFLECTION_WARN.compareAndSet(false, true)) {
            AutomataMod.LOGGER.warn("AquaAcrobatics reflection issue ({}): {}", detail, cause.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private static void ensureReflectionInit() {
        if (reflectionInit || !LOADED) {
            return;
        }
        synchronized (AquaAcrobaticsCompat.class) {
            if (reflectionInit) {
                return;
            }
            try {
                Class<?> iface = Class.forName("com.fuzs.aquaacrobatics.client.model.IModelBipedSwimming");
                setSwimAnimationMethod = iface.getMethod("setSwimAnimation", float.class);
            } catch (Throwable t) {
                logReflectionFailureOnce("IModelBipedSwimming", t);
            }
            try {
                Class<?> miscCfg = Class.forName("com.fuzs.aquaacrobatics.config.ConfigHandler$MiscellaneousConfig");
                slowAirReplenishField = miscCfg.getField("slowAirReplenish");
                try {
                    bubbleColumnsEnabledField = miscCfg.getField("bubbleColumns");
                } catch (Throwable ignored) {
                }
            } catch (Throwable t) {
                logReflectionFailureOnce("MiscellaneousConfig", t);
            }
            try {
                Class<?> proxyCls = Class.forName("com.fuzs.aquaacrobatics.proxy.CommonProxy");
                bubbleColumnBlockField = proxyCls.getField("BUBBLE_COLUMN");
                refreshBubbleColumnBlock();
            } catch (Throwable t) {
                logReflectionFailureOnce("CommonProxy.BUBBLE_COLUMN", t);
            }
            try {
                Class<?> bubbleCls = Class.forName("com.fuzs.aquaacrobatics.block.BlockBubbleColumn");
                Field dragField = bubbleCls.getField("DRAG");
                Object raw = dragField.get(null);
                if (raw instanceof IProperty<?> prop && prop.getValueClass() == Boolean.class) {
                    bubbleDragProperty = (IProperty<Boolean>) prop;
                }
            } catch (Throwable ignored) {
            }
            reflectionInit = true;
        }
    }

    private static void refreshBubbleColumnBlock() {
        if (bubbleColumnBlock != null || bubbleColumnBlockField == null) {
            return;
        }
        try {
            Object raw = bubbleColumnBlockField.get(null);
            if (raw instanceof Block block) {
                bubbleColumnBlock = block;
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean isSlowAirReplenishEnabled() {
        if (!LOADED) {
            return false;
        }
        ensureReflectionInit();
        if (slowAirReplenishField != null) {
            try {
                return slowAirReplenishField.getBoolean(null);
            } catch (Throwable t) {
                logReflectionFailureOnce("slowAirReplenish", t);
            }
        }
        return false;
    }

    public static boolean isBubbleColumnsEnabled() {
        if (!LOADED) {
            return false;
        }
        ensureReflectionInit();
        if (bubbleColumnsEnabledField != null) {
            try {
                return bubbleColumnsEnabledField.getBoolean(null);
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    public static boolean isBubbleColumn(@Nullable IBlockState state) {
        if (!LOADED || state == null) {
            return false;
        }
        ensureReflectionInit();
        if (bubbleColumnBlock == null) {
            refreshBubbleColumnBlock();
        }
        return bubbleColumnBlock != null && state.getBlock() == bubbleColumnBlock;
    }

    public static boolean isDownwardDragBubbleColumn(@Nullable IBlockState state) {
        if (!isBubbleColumn(state) || state == null) {
            return false;
        }
        IProperty<Boolean> prop = bubbleDragProperty;
        if (prop != null && state.getPropertyKeys().contains(prop)) {
            return Boolean.TRUE.equals(state.getValue(prop));
        }
        return false;
    }

    public static boolean isAirRefillBubbleColumn(@Nullable IBlockState state) {
        return isBubbleColumnsEnabled() && isBubbleColumn(state) && !isDownwardDragBubbleColumn(state);
    }

    public static boolean isUpwardBubbleColumn(@Nullable IBlockState state) {
        return isAirRefillBubbleColumn(state);
    }

    public static boolean isSwimmableWater(@Nullable IBlockState state) {
        if (state == null) {
            return false;
        }
        Material mat = state.getMaterial();
        if (mat == Material.LAVA) {
            return false;
        }
        if (mat == Material.WATER || isBubbleColumn(state)) {
            return true;
        }
        if (state.getBlock() instanceof IFluidBlock fluidBlock) {
            Fluid fluid = fluidBlock.getFluid();
            return fluid != null && fluid == FluidRegistry.WATER;
        }
        return false;
    }

    @SideOnly(Side.CLIENT)
    public static void applyModelSwimAnimation(@Nullable ModelBiped model, float swimAnimation) {
        if (!LOADED || model == null) {
            return;
        }
        ensureReflectionInit();
        Method method = setSwimAnimationMethod;
        if (method != null && method.getDeclaringClass().isInstance(model)) {
            try {
                method.invoke(model, swimAnimation);
            } catch (Throwable t) {
                logReflectionFailureOnce("setSwimAnimation", t);
            }
        }
    }

    public static float lerpSwimHeadPitchRad(float swimAnimation, float currentPitchRad) {
        if (swimAnimation <= 0.0F) {
            return currentPitchRad;
        }
        return rotLerpRad(swimAnimation, currentPitchRad, SWIM_HEAD_PITCH_RAD);
    }

    private static float rotLerpRad(float factor, float fromRad, float toRad) {
        float diff = (toRad - fromRad) % TWO_PI;
        if (diff < -PI) {
            diff += TWO_PI;
        }
        if (diff >= PI) {
            diff -= TWO_PI;
        }
        return fromRad + factor * diff;
    }
}
