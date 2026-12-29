package com.x4yi.automata.compat;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.FakePlayerService;

final class SpartanBoomerangTracker {

    private static final long TRACKED_BOOMERANG_TTL_TICKS = 600L;
    private static final Map<UUID, Map<UUID, Long>> TRACKED_BOOMERANGS = new HashMap<>();

    private SpartanBoomerangTracker() {}

    static void clearAll() {
        synchronized (TRACKED_BOOMERANGS) {
            TRACKED_BOOMERANGS.clear();
        }
    }

    static void removeBot(UUID botUuid) {
        if (botUuid == null) {
            return;
        }
        synchronized (TRACKED_BOOMERANGS) {
            TRACKED_BOOMERANGS.remove(botUuid);
        }
    }

    static void recordThrownBoomerang(Entity projectile, EntityAutomaton owner) {
        long now = owner.world != null ? owner.world.getTotalWorldTime() : 0L;
        synchronized (TRACKED_BOOMERANGS) {
            TRACKED_BOOMERANGS
                    .computeIfAbsent(owner.getUniqueID(), k -> new HashMap<>(4))
                    .put(projectile.getUniqueID(), now + TRACKED_BOOMERANG_TTL_TICKS);
        }
    }

    static boolean hasBoomerangInFlight(EntityAutomaton bot) {
        if (!SpartanWeaponryCompat.isLoaded() || !(bot.world instanceof WorldServer ws)) {
            return false;
        }
        long now = ws.getTotalWorldTime();
        Map<UUID, Long> copy;
        synchronized (TRACKED_BOOMERANGS) {
            Map<UUID, Long> existing = TRACKED_BOOMERANGS.get(bot.getUniqueID());
            if (existing == null || existing.isEmpty()) {
                return false;
            }
            copy = new HashMap<>(existing);
        }
        boolean anyAlive = false;
        for (Map.Entry<UUID, Long> entry : copy.entrySet()) {
            UUID projUuid = entry.getKey();
            long expiresAt = entry.getValue();
            Entity entity = ws.getEntityFromUuid(projUuid);
            if (entity instanceof EntityArrow arrow && arrow.isEntityAlive() && SpartanWeaponryCompat.isBoomerangEntity(arrow)) {
                anyAlive = true;
            } else if (entity != null || now >= expiresAt) {
                removeTracked(bot.getUniqueID(), projUuid);
            }
        }
        return anyAlive;
    }

    static void tickBoomerangReturn(EntityAutomaton bot) {
        if (!SpartanWeaponryCompat.isLoaded() || !(bot.world instanceof WorldServer ws)) {
            return;
        }
        long now = ws.getTotalWorldTime();
        Map<UUID, Long> copy;
        synchronized (TRACKED_BOOMERANGS) {
            Map<UUID, Long> existing = TRACKED_BOOMERANGS.get(bot.getUniqueID());
            if (existing == null || existing.isEmpty()) {
                return;
            }
            copy = new HashMap<>(existing);
        }
        for (Map.Entry<UUID, Long> entry : copy.entrySet()) {
            UUID projUuid = entry.getKey();
            long expiresAt = entry.getValue();
            Entity entity = ws.getEntityFromUuid(projUuid);
            if (entity == null) {
                if (now >= expiresAt) {
                    removeTracked(bot.getUniqueID(), projUuid);
                }
                continue;
            }
            if (!(entity instanceof EntityArrow arrow)
                    || !arrow.isEntityAlive()
                    || arrow.shootingEntity != bot
                    || !SpartanWeaponryCompat.isBoomerangEntity(arrow)) {
                removeTracked(bot.getUniqueID(), projUuid);
                continue;
            }
            if (arrow.ticksExisted >= 10 && bot.getDistanceSq(arrow) <= 5.25D) {
                if (absorbReturningBoomerangEntity(ws, bot, arrow)) {
                    removeTracked(bot.getUniqueID(), projUuid);
                    continue;
                }
            }
            if (arrow.ticksExisted >= 14) {
                double dx = bot.posX - arrow.posX;
                double dy = (bot.posY + bot.getEyeHeight() * 0.7D) - arrow.posY;
                double dz = bot.posZ - arrow.posZ;
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dist > 0.25D) {
                    double speed = 0.85D;
                    arrow.motionX = (dx / dist) * speed;
                    arrow.motionY = (dy / dist) * speed;
                    arrow.motionZ = (dz / dist) * speed;
                }
            }
        }
    }

    static boolean absorbReturningBoomerangEntity(WorldServer ws, EntityAutomaton bot, EntityArrow arrow) {
        ItemStack projStack = SpartanWeaponryCompat.readThrownWeaponStack(arrow);
        if (!projStack.isEmpty()) {
            if (tryMergeIntoPlaceholder(bot, projStack)) {
                arrow.setDead();
                return true;
            }
            if (FakePlayerService.pickupThrownProjectileAsFakePlayer(ws, bot, arrow)) {
                return true;
            }
            ItemStack rem = ItemHandlerHelper.insertItemStacked(bot.getInventory().getCombinedInventory(), projStack.copy(), false);
            if (rem.isEmpty()) {
                arrow.setDead();
                return true;
            }
            return false;
        }
        return FakePlayerService.pickupThrownProjectileAsFakePlayer(ws, bot, arrow);
    }

    static boolean tryMergeIntoPlaceholder(EntityAutomaton bot, ItemStack incoming) {
        if (incoming.isEmpty() || !SpartanWeaponryCompat.isBoomerang(incoming)) {
            return false;
        }
        int incomingAmmo = Math.max(1, SpartanWeaponryCompat.getRemainingThrowingAmmo(incoming));
        ItemStack main = bot.getHeldItemMainhand();
        if (matchesBoomerangPlaceholder(main, incoming)) {
            ItemStack merged = mergeReturnedStack(main, incoming, incomingAmmo);
            bot.setHeldItem(net.minecraft.util.EnumHand.MAIN_HAND, merged);
            return true;
        }
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack slotStack = inv.getStackInSlot(i);
            if (matchesBoomerangPlaceholder(slotStack, incoming)) {
                ItemStack merged = mergeReturnedStack(slotStack, incoming, incomingAmmo);
                inv.setStackInSlot(i, merged);
                return true;
            }
        }
        return false;
    }

    private static boolean matchesBoomerangPlaceholder(ItemStack placeholder, ItemStack incoming) {
        if (placeholder.isEmpty() || !SpartanWeaponryCompat.isBoomerang(placeholder)) {
            return false;
        }
        if (placeholder.getItem() != incoming.getItem()) {
            return false;
        }
        if (SpartanWeaponryCompat.getRemainingThrowingAmmo(placeholder) > 0) {
            return false;
        }
        UUID incUuid = readSpartanUuid(incoming);
        UUID phUuid = readSpartanUuid(placeholder);
        if (incUuid != null || phUuid != null) {
            return incUuid != null && incUuid.equals(phUuid);
        }
        return placeholder.getEnchantmentTagList().equals(incoming.getEnchantmentTagList());
    }

    private static ItemStack mergeReturnedStack(ItemStack placeholder, ItemStack incoming, int ammoAmount) {
        ItemStack merged = incoming.copy();
        merged.setCount(1);
        SpartanWeaponryCompat.setThrowingAmmo(merged, ammoAmount);
        return merged;
    }

    @Nullable
    private static UUID readSpartanUuid(ItemStack stack) {
        if (stack.isEmpty() || !stack.hasTagCompound()) {
            return null;
        }
        NBTTagCompound tag = stack.getTagCompound();
        return tag != null && tag.hasUniqueId("UUID") ? tag.getUniqueId("UUID") : null;
    }

    private static void removeTracked(UUID ownerUuid, UUID projUuid) {
        synchronized (TRACKED_BOOMERANGS) {
            Map<UUID, Long> existing = TRACKED_BOOMERANGS.get(ownerUuid);
            if (existing != null) {
                existing.remove(projUuid);
                if (existing.isEmpty()) {
                    TRACKED_BOOMERANGS.remove(ownerUuid);
                }
            }
        }
    }
}
