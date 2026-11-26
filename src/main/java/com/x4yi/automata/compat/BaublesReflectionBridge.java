package com.x4yi.automata.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import javax.annotation.Nullable;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.fml.common.Loader;

final class BaublesReflectionBridge {

    private static final String MOD_ID = "baubles";

    private static volatile boolean loadedChecked;
    private static volatile boolean loadedCached;
    private static volatile boolean reflectionInit;

    @Nullable
    static Class<?> iBaubleClass;
    @Nullable
    static Capability<?> capItemBauble;
    @Nullable
    static Class<?> baubleTypeClass;
    @Nullable
    static Method hasSlotMethod;
    @Nullable
    static Method getValidSlotsMethod;
    @Nullable
    static Method getBaublesHandlerMethod;
    @Nullable
    static Method getBaubleTypeMethod;
    @Nullable
    static Method onWornTickMethod;
    @Nullable
    static Method onEquippedMethod;
    @Nullable
    static Method onUnequippedMethod;
    @Nullable
    static Method canEquipMethod;
    @Nullable
    static Method canUnequipMethod;
    @Nullable
    static Method handlerGetSlotsMethod;
    @Nullable
    static Method handlerGetStackMethod;
    @Nullable
    static Method handlerSetStackMethod;
    @Nullable
    static Class<?> baublesContainerClass;

    private BaublesReflectionBridge() {}

    static boolean isLoaded() {
        if (!loadedChecked) {
            try {
                loadedCached = Loader.isModLoaded(MOD_ID);
            } catch (Throwable ignored) {
                loadedCached = false;
            }
            loadedChecked = true;
        }
        return loadedCached;
    }

    static void ensureReflection() {
        if (reflectionInit) {
            return;
        }
        initReflectionSync();
    }

    private static synchronized void initReflectionSync() {
        if (reflectionInit) {
            return;
        }
        if (isLoaded()) {
            try {
                Class<?> baubleCls = Class.forName("baubles.api.IBauble");
                Method getType = baubleCls.getMethod("getBaubleType", ItemStack.class);
                Method wornTick = baubleCls.getMethod("onWornTick", ItemStack.class, EntityLivingBase.class);
                Method equipped = baubleCls.getMethod("onEquipped", ItemStack.class, EntityLivingBase.class);
                Method unequipped = baubleCls.getMethod("onUnequipped", ItemStack.class, EntityLivingBase.class);
                Method canEq = baubleCls.getMethod("canEquip", ItemStack.class, EntityLivingBase.class);
                Method canUneq = null;
                try {
                    canUneq = baubleCls.getMethod("canUnequip", ItemStack.class, EntityLivingBase.class);
                } catch (NoSuchMethodException ignored) {
                }

                Class<?> capsClass = Class.forName("baubles.api.cap.BaublesCapabilities");
                Field capField = capsClass.getField("CAPABILITY_ITEM_BAUBLE");
                Capability<?> cap = (Capability<?>) capField.get(null);

                Class<?> typeCls = Class.forName("baubles.api.BaubleType");
                Method hasSlot = typeCls.getMethod("hasSlot", int.class);
                Method validSlots = typeCls.getMethod("getValidSlots");

                Class<?> apiClass = Class.forName("baubles.api.BaublesApi");
                Method getHandler = apiClass.getMethod("getBaublesHandler", EntityPlayer.class);

                Class<?> handlerClass = Class.forName("baubles.api.cap.IBaublesItemHandler");
                Method hGetSlots = handlerClass.getMethod("getSlots");
                Method hGetStack = handlerClass.getMethod("getStackInSlot", int.class);
                Method hSetStack = handlerClass.getMethod("setStackInSlot", int.class, ItemStack.class);

                Class<?> containerCls = null;
                try {
                    containerCls = Class.forName("baubles.api.cap.BaublesContainer");
                } catch (Throwable ignored) {
                }

                iBaubleClass = baubleCls;
                getBaubleTypeMethod = getType;
                onWornTickMethod = wornTick;
                onEquippedMethod = equipped;
                onUnequippedMethod = unequipped;
                canEquipMethod = canEq;
                canUnequipMethod = canUneq;
                capItemBauble = cap;
                baubleTypeClass = typeCls;
                hasSlotMethod = hasSlot;
                getValidSlotsMethod = validSlots;
                getBaublesHandlerMethod = getHandler;
                handlerGetSlotsMethod = hGetSlots;
                handlerGetStackMethod = hGetStack;
                handlerSetStackMethod = hSetStack;
                baublesContainerClass = containerCls;
            } catch (Throwable ignored) {
                iBaubleClass = null;
                capItemBauble = null;
            }
        }
        reflectionInit = true;
    }

    static int probeExpandedSlotCount(int baseMax) {
        int maxSlots = baseMax;
        if (baublesContainerClass != null && handlerGetSlotsMethod != null) {
            try {
                Object container = baublesContainerClass.getDeclaredConstructor().newInstance();
                Object slotsObj = handlerGetSlotsMethod.invoke(container);
                if (slotsObj instanceof Integer n && n > maxSlots) {
                    maxSlots = n;
                }
            } catch (Throwable ignored) {
            }
        }
        return maxSlots;
    }

    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Object resolveBauble(ItemStack stack) {
        if (stack.isEmpty() || !isLoaded()) {
            return null;
        }
        ensureReflection();
        if (iBaubleClass != null && iBaubleClass.isInstance(stack.getItem())) {
            return stack.getItem();
        }
        if (capItemBauble != null && stack.hasCapability((Capability) capItemBauble, null)) {
            return stack.getCapability((Capability) capItemBauble, null);
        }
        return null;
    }
}
