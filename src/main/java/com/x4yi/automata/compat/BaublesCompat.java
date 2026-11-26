package com.x4yi.automata.compat;

import java.lang.reflect.Method;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.DamageSource;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.inventory.AutomatonInventory;
import com.x4yi.automata.world.FakePlayerService;

public final class BaublesCompat {

    public static final int DEFAULT_BAUBLE_SLOT_COUNT = 7;

    private static volatile int cachedSlotCount = -1;
    private static final ThreadLocal<Boolean> FORWARDING_HURT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private BaublesCompat() {}

    public static boolean isLoaded() {
        return BaublesReflectionBridge.isLoaded();
    }

    public static int getConfiguredSlotCount() {
        if (!isLoaded()) {
            return 0;
        }
        int cached = cachedSlotCount;
        if (cached > 0) {
            return cached;
        }
        BaublesReflectionBridge.ensureReflection();
        int maxSlots = DEFAULT_BAUBLE_SLOT_COUNT;
        if (BaublesReflectionBridge.baubleTypeClass != null && BaublesReflectionBridge.getValidSlotsMethod != null) {
            try {
                Object[] types = BaublesReflectionBridge.baubleTypeClass.getEnumConstants();
                if (types != null) {
                    for (Object type : types) {
                        int[] valid = (int[]) BaublesReflectionBridge.getValidSlotsMethod.invoke(type);
                        if (valid != null) {
                            for (int slot : valid) {
                                if (slot + 1 > maxSlots) {
                                    maxSlots = slot + 1;
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        maxSlots = BaublesReflectionBridge.probeExpandedSlotCount(maxSlots);
        cachedSlotCount = maxSlots;
        return maxSlots;
    }

    public static String getSlotTypeName(int slot) {
        BaublesReflectionBridge.ensureReflection();
        if (BaublesReflectionBridge.baubleTypeClass != null && BaublesReflectionBridge.hasSlotMethod != null) {
            try {
                Object[] types = BaublesReflectionBridge.baubleTypeClass.getEnumConstants();
                if (types != null) {
                    for (Object type : types) {
                        String name = type.toString();
                        if ("TRINKET".equals(name)) {
                            continue;
                        }
                        if (Boolean.TRUE.equals(BaublesReflectionBridge.hasSlotMethod.invoke(type, slot))) {
                            return name;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return switch (slot) {
            case 0 -> "AMULET";
            case 1, 2 -> "RING";
            case 3 -> "BELT";
            case 4 -> "HEAD";
            case 5 -> "BODY";
            case 6 -> "CHARM";
            default -> "TRINKET";
        };
    }

    public static boolean isBaubleItem(ItemStack stack) {
        return BaublesReflectionBridge.resolveBauble(stack) != null;
    }

    public static boolean canEquipInSlot(ItemStack stack, int slot, @Nullable EntityLivingBase wearer) {
        if (!isLoaded() || stack.isEmpty() || slot < 0 || slot >= getConfiguredSlotCount()) {
            return false;
        }
        Object bauble = BaublesReflectionBridge.resolveBauble(stack);
        if (bauble == null || BaublesReflectionBridge.getBaubleTypeMethod == null) {
            return false;
        }
        boolean slotMatches;
        try {
            Object typeObj = BaublesReflectionBridge.getBaubleTypeMethod.invoke(bauble, stack);
            if (typeObj == null) {
                return false;
            }
            if (BaublesReflectionBridge.hasSlotMethod != null) {
                slotMatches = Boolean.TRUE.equals(BaublesReflectionBridge.hasSlotMethod.invoke(typeObj, slot));
            } else {
                String typeName = typeObj.toString();
                slotMatches = "TRINKET".equals(typeName) || typeName.equals(getSlotTypeName(slot));
            }
        } catch (Throwable ignored) {
            return false;
        }
        if (!slotMatches) {
            return false;
        }
        if (wearer == null || BaublesReflectionBridge.canEquipMethod == null) {
            return true;
        }
        if (wearer instanceof EntityAutomaton bot && bot.world instanceof WorldServer ws) {
            return FakePlayerService.queryCanEquipBauble(ws, bot, fake -> invokeBooleanCheck(
                    BaublesReflectionBridge.canEquipMethod, bauble, stack, fake, false));
        }
        return invokeBooleanCheck(BaublesReflectionBridge.canEquipMethod, bauble, stack, wearer, false);
    }

    public static boolean canUnequipFromSlot(ItemStack stack, int slot, @Nullable EntityLivingBase wearer) {
        if (!isLoaded() || stack.isEmpty()) {
            return true;
        }
        Object bauble = BaublesReflectionBridge.resolveBauble(stack);
        if (bauble == null || BaublesReflectionBridge.canUnequipMethod == null || wearer == null) {
            return true;
        }
        if (wearer instanceof EntityAutomaton bot && bot.world instanceof WorldServer ws) {
            return FakePlayerService.queryCanUnequipBauble(ws, bot, fake -> invokeBooleanCheck(
                    BaublesReflectionBridge.canUnequipMethod, bauble, stack, fake, true));
        }
        return invokeBooleanCheck(BaublesReflectionBridge.canUnequipMethod, bauble, stack, wearer, true);
    }

    private static boolean invokeBooleanCheck(
            @Nullable Method method,
            Object bauble,
            ItemStack stack,
            EntityLivingBase target,
            boolean defaultOnError) {
        if (method == null) {
            return true;
        }
        try {
            Object allowed = method.invoke(bauble, stack, target);
            return !(allowed instanceof Boolean b) || b;
        } catch (java.lang.reflect.InvocationTargetException ite) {
            return ite.getCause() instanceof ClassCastException || defaultOnError;
        } catch (Throwable ignored) {
            return defaultOnError;
        }
    }

    public static void onEquipped(@Nullable EntityAutomaton bot, ItemStack stack) {
        invokeLifecycle(bot, stack, BaublesReflectionBridge.onEquippedMethod);
    }

    public static void onUnequipped(@Nullable EntityAutomaton bot, ItemStack stack) {
        invokeLifecycle(bot, stack, BaublesReflectionBridge.onUnequippedMethod);
    }

    private static void invokeLifecycle(@Nullable EntityAutomaton bot, ItemStack stack, @Nullable Method method) {
        if (bot == null || stack.isEmpty() || !(bot.world instanceof WorldServer ws) || !isLoaded()) {
            return;
        }
        Object bauble = BaublesReflectionBridge.resolveBauble(stack);
        if (bauble == null || method == null) {
            return;
        }
        IItemHandlerModifiable local = bot.getInventory().getBaublesInventory();
        int matchingSlot = -1;
        for (int i = 0; i < local.getSlots(); i++) {
            if (local.getStackInSlot(i) == stack) {
                matchingSlot = i;
                break;
            }
        }
        final int targetSlot = matchingSlot;
        FakePlayerService.invokeBaubleLifecycle(ws, bot, targetSlot >= 0, fake -> {
            ItemStack argStack = stack;
            if (targetSlot >= 0
                    && BaublesReflectionBridge.getBaublesHandlerMethod != null
                    && BaublesReflectionBridge.handlerGetSlotsMethod != null
                    && BaublesReflectionBridge.handlerGetStackMethod != null) {
                try {
                    Object handler = BaublesReflectionBridge.getBaublesHandlerMethod.invoke(null, fake);
                    if (handler != null) {
                        int remoteSlots = (Integer) BaublesReflectionBridge.handlerGetSlotsMethod.invoke(handler);
                        if (targetSlot < remoteSlots) {
                            ItemStack remote = (ItemStack) BaublesReflectionBridge.handlerGetStackMethod.invoke(handler, targetSlot);
                            if (remote != null && !remote.isEmpty()) {
                                argStack = remote;
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            try {
                method.invoke(bauble, argStack, fake);
            } catch (Throwable ignored) {
            }
        });
    }

    public static void syncToFakePlayer(AutomatonInventory inv, FakePlayer fake) {
        if (!isLoaded()) {
            return;
        }
        BaublesReflectionBridge.ensureReflection();
        if (BaublesReflectionBridge.getBaublesHandlerMethod == null
                || BaublesReflectionBridge.handlerSetStackMethod == null
                || BaublesReflectionBridge.handlerGetSlotsMethod == null) {
            return;
        }
        try {
            Object handler = BaublesReflectionBridge.getBaublesHandlerMethod.invoke(null, fake);
            if (handler == null) {
                return;
            }
            int remoteSlots = (Integer) BaublesReflectionBridge.handlerGetSlotsMethod.invoke(handler);
            IItemHandlerModifiable local = inv.getBaublesInventory();
            int localSlots = local.getSlots();
            for (int i = 0; i < remoteSlots; i++) {
                ItemStack localStack = i < localSlots ? local.getStackInSlot(i) : ItemStack.EMPTY;
                ItemStack remoteStack = BaublesReflectionBridge.handlerGetStackMethod != null
                        ? (ItemStack) BaublesReflectionBridge.handlerGetStackMethod.invoke(handler, i)
                        : ItemStack.EMPTY;
                if (!ItemStack.areItemStacksEqual(localStack, remoteStack)) {
                    BaublesReflectionBridge.handlerSetStackMethod.invoke(
                            handler, i, localStack.isEmpty() ? ItemStack.EMPTY : localStack.copy());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void syncFromFakePlayer(AutomatonInventory inv, FakePlayer fake) {
        if (!isLoaded()) {
            return;
        }
        BaublesReflectionBridge.ensureReflection();
        if (BaublesReflectionBridge.getBaublesHandlerMethod == null
                || BaublesReflectionBridge.handlerGetStackMethod == null
                || BaublesReflectionBridge.handlerGetSlotsMethod == null) {
            return;
        }
        try {
            Object handler = BaublesReflectionBridge.getBaublesHandlerMethod.invoke(null, fake);
            if (handler == null) {
                return;
            }
            int remoteSlots = (Integer) BaublesReflectionBridge.handlerGetSlotsMethod.invoke(handler);
            IItemHandlerModifiable local = inv.getBaublesInventory();
            int count = Math.min(remoteSlots, local.getSlots());
            for (int i = 0; i < count; i++) {
                ItemStack remoteStack = (ItemStack) BaublesReflectionBridge.handlerGetStackMethod.invoke(handler, i);
                ItemStack safeRemote = remoteStack == null || remoteStack.isEmpty() ? ItemStack.EMPTY : remoteStack;
                ItemStack localStack = local.getStackInSlot(i);
                if (!ItemStack.areItemStacksEqual(localStack, safeRemote)) {
                    inv.setBaubleSlotSilent(i, safeRemote.isEmpty() ? ItemStack.EMPTY : safeRemote.copy());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static void tickWornBaubles(AutomatonInventory inv, FakePlayer fake) {
        if (!isLoaded()) {
            return;
        }
        BaublesReflectionBridge.ensureReflection();
        if (BaublesReflectionBridge.onWornTickMethod == null) {
            return;
        }
        Object handler = null;
        int remoteSlots = 0;
        if (BaublesReflectionBridge.getBaublesHandlerMethod != null
                && BaublesReflectionBridge.handlerGetSlotsMethod != null
                && BaublesReflectionBridge.handlerGetStackMethod != null) {
            try {
                handler = BaublesReflectionBridge.getBaublesHandlerMethod.invoke(null, fake);
                if (handler != null) {
                    remoteSlots = (Integer) BaublesReflectionBridge.handlerGetSlotsMethod.invoke(handler);
                }
            } catch (Throwable ignored) {
                handler = null;
            }
        }
        IItemHandlerModifiable local = inv.getBaublesInventory();
        int count = local.getSlots();
        for (int i = 0; i < count; i++) {
            ItemStack stack;
            if (handler != null && i < remoteSlots) {
                try {
                    stack = (ItemStack) BaublesReflectionBridge.handlerGetStackMethod.invoke(handler, i);
                } catch (Throwable ignored) {
                    stack = local.getStackInSlot(i);
                }
            } else {
                stack = local.getStackInSlot(i);
            }
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            Object bauble = BaublesReflectionBridge.resolveBauble(stack);
            if (bauble != null) {
                try {
                    BaublesReflectionBridge.onWornTickMethod.invoke(bauble, stack, fake);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static boolean hasAnyWornBauble(AutomatonInventory inv) {
        IItemHandlerModifiable local = inv.getBaublesInventory();
        for (int i = 0; i < local.getSlots(); i++) {
            if (!local.getStackInSlot(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public static float forwardHurtToBaubles(
            WorldServer world,
            EntityAutomaton bot,
            DamageSource source,
            float amount) {
        if (amount <= 0.0F || !isLoaded() || !hasAnyWornBauble(bot.getInventory()) || FORWARDING_HURT.get()) {
            return amount;
        }
        FORWARDING_HURT.set(Boolean.TRUE);
        try {
            return FakePlayerService.runBaublesHurtEvent(world, bot, source, amount);
        } finally {
            FORWARDING_HURT.set(Boolean.FALSE);
        }
    }
}
