package com.x4yi.automata.world;

import java.lang.reflect.Field;

import javax.annotation.Nullable;

import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.ai.jobs.RangedAmmoResolver;
import com.x4yi.automata.compat.ModdedWeaponCompat;
import com.x4yi.automata.compat.SpartanWeaponryCompat;
import com.x4yi.automata.entity.EntityAutomaton;

final class FakePlayerProjectileBridge {

    @Nullable
    private static Field throwerField;
    private static volatile boolean throwerFieldResolved;

    private FakePlayerProjectileBridge() {}

    static boolean releaseBowShot(
            WorldServer world,
            EntityAutomaton automaton,
            IItemHandlerModifiable inv,
            int arrowSlot,
            int chargeTicks) {
        ItemStack bow = automaton.getHeldItemMainhand();
        if (bow.isEmpty()) {
            return false;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "releaseBowShot", Boolean.FALSE, true, fake -> {
            fake.motionX = 0.0D;
            fake.motionY = 0.0D;
            fake.motionZ = 0.0D;
            ItemStack arrowOriginal = ItemStack.EMPTY;
            boolean stagedArrow = arrowSlot >= 0 && arrowSlot < inv.getSlots();
            if (stagedArrow) {
                ItemStack slotStack = inv.getStackInSlot(arrowSlot);
                arrowOriginal = slotStack.copy();
                fake.inventory.mainInventory.set(1, slotStack.copy());
            } else if (ModdedWeaponCompat.isNoCubesSelfAmmo(bow)) {
                fake.inventory.mainInventory.set(0, bow);
            }
            try {
                int timeLeft = Math.max(0, bow.getMaxItemUseDuration() - chargeTicks);
                if (ModdedWeaponCompat.isNoCubesTickRangedWeapon(bow) || RangedAmmoResolver.isBeamOverride(bow)) {
                    bow.getItem().onUsingTick(bow, fake, timeLeft);
                } else {
                    bow.onPlayerStoppedUsing(world, fake, timeLeft);
                }
                rebindSpawnedProjectiles(world, fake, automaton);
                if (stagedArrow) {
                    ItemStack afterArrow = fake.inventory.mainInventory.get(1);
                    if (!ItemStack.areItemStacksEqual(arrowOriginal, afterArrow)) {
                        inv.setStackInSlot(arrowSlot, afterArrow.isEmpty() ? ItemStack.EMPTY : afterArrow.copy());
                    }
                }
                FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
                return true;
            } finally {
                if (stagedArrow) {
                    fake.inventory.mainInventory.set(1, ItemStack.EMPTY);
                }
            }
        });
    }

    static boolean fireOrLoadCrossbow(
            WorldServer world,
            EntityAutomaton automaton,
            IItemHandlerModifiable inv,
            int boltSlot,
            int chargeTicks) {
        ItemStack crossbow = automaton.getHeldItemMainhand();
        if (crossbow.isEmpty()) {
            return false;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "fireOrLoadCrossbow", Boolean.FALSE, true, fake -> {
            fake.motionX = 0.0D;
            fake.motionY = 0.0D;
            fake.motionZ = 0.0D;
            boolean alreadyLoaded = SpartanWeaponryCompat.isCrossbowLoaded(crossbow);
            if (alreadyLoaded) {
                int aimTicks = Math.max(chargeTicks, SpartanWeaponryCompat.getCrossbowAimTicks(crossbow));
                int timeLeft = Math.max(0, crossbow.getMaxItemUseDuration() - aimTicks);
                crossbow.onPlayerStoppedUsing(world, fake, timeLeft);
                rebindSpawnedProjectiles(world, fake, automaton);
                FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
                return true;
            }
            ItemStack boltOriginal = ItemStack.EMPTY;
            boolean stagedBolt = boltSlot >= 0 && boltSlot < inv.getSlots();
            if (stagedBolt) {
                ItemStack slotStack = inv.getStackInSlot(boltSlot);
                boltOriginal = slotStack.copy();
                fake.inventory.mainInventory.set(1, slotStack.copy());
            }
            try {
                ItemStack finished = crossbow.onItemUseFinish(world, fake);
                fake.setHeldItem(EnumHand.MAIN_HAND, finished.isEmpty() ? ItemStack.EMPTY : finished);
                if (stagedBolt) {
                    ItemStack afterBolt = fake.inventory.mainInventory.get(1);
                    if (!ItemStack.areItemStacksEqual(boltOriginal, afterBolt)) {
                        inv.setStackInSlot(boltSlot, afterBolt.isEmpty() ? ItemStack.EMPTY : afterBolt.copy());
                    }
                }
                FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
                return true;
            } finally {
                if (stagedBolt) {
                    fake.inventory.mainInventory.set(1, ItemStack.EMPTY);
                }
            }
        });
    }

    static boolean pickupThrownProjectileAsFakePlayer(
            WorldServer world,
            EntityAutomaton automaton,
            EntityArrow thrown) {
        if (thrown == null || thrown.isDead) {
            return false;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "pickupThrownProjectile", Boolean.FALSE, false, fake -> {
            fake.setPosition(automaton.posX, automaton.posY, automaton.posZ);
            IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
            int maxAux = fake.inventory.mainInventory.size() - 1;
            int[] mappedSlots = new int[maxAux];
            ItemStack[] before = new ItemStack[maxAux];
            int mappedCount = 0;

            for (int i = 0; i < inv.getSlots() && mappedCount < maxAux; i++) {
                ItemStack stack = inv.getStackInSlot(i);
                if (SpartanWeaponryCompat.isThrowableWeapon(stack)) {
                    mappedSlots[mappedCount] = i;
                    before[mappedCount] = stack.copy();
                    fake.inventory.mainInventory.set(mappedCount + 1, stack.copy());
                    mappedCount++;
                }
            }
            for (int i = 0; i < inv.getSlots() && mappedCount < maxAux; i++) {
                ItemStack stack = inv.getStackInSlot(i);
                if (!SpartanWeaponryCompat.isThrowableWeapon(stack)) {
                    mappedSlots[mappedCount] = i;
                    before[mappedCount] = stack.copy();
                    fake.inventory.mainInventory.set(mappedCount + 1, stack.copy());
                    mappedCount++;
                }
            }

            thrown.onCollideWithPlayer(fake);

            for (int idx = 0; idx < mappedCount; idx++) {
                ItemStack after = fake.inventory.mainInventory.get(idx + 1);
                fake.inventory.mainInventory.set(idx + 1, ItemStack.EMPTY);
                if (!ItemStack.areItemStacksEqual(before[idx], after)) {
                    inv.setStackInSlot(mappedSlots[idx], after.isEmpty() ? ItemStack.EMPTY : after.copy());
                }
            }
            for (int s = mappedCount + 1; s < fake.inventory.mainInventory.size(); s++) {
                ItemStack overflow = fake.inventory.mainInventory.get(s);
                if (!overflow.isEmpty()) {
                    fake.inventory.mainInventory.set(s, ItemStack.EMPTY);
                    ItemStack rem = ItemHandlerHelper.insertItemStacked(inv, overflow.copy(), false);
                    if (!rem.isEmpty()) {
                        automaton.entityDropItem(rem, 0.0F);
                    }
                }
            }
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            return thrown.isDead;
        });
    }

    private static void rebindSpawnedProjectiles(WorldServer world, FakePlayer fake, EntityAutomaton automaton) {
        AxisAlignedBB box = automaton.getEntityBoundingBox().grow(5.0D);
        for (EntityArrow arrow : world.getEntitiesWithinAABB(EntityArrow.class, box)) {
            if (arrow.shootingEntity == fake) {
                arrow.shootingEntity = automaton;
                SpartanWeaponryCompat.tagProjectileOwner(arrow, automaton);
            }
        }
        Field field = getThrowerField();
        if (field == null) {
            return;
        }
        for (EntityThrowable proj : world.getEntitiesWithinAABB(EntityThrowable.class, box)) {
            if (proj.getThrower() == fake) {
                try {
                    field.set(proj, automaton);
                } catch (IllegalAccessException ignored) {
                }
            }
        }
    }

    @Nullable
    private static Field getThrowerField() {
        if (!throwerFieldResolved) {
            synchronized (FakePlayerProjectileBridge.class) {
                if (!throwerFieldResolved) {
                    for (String name : new String[] {"thrower", "field_70192_c"}) {
                        try {
                            Field f = EntityThrowable.class.getDeclaredField(name);
                            f.setAccessible(true);
                            throwerField = f;
                            break;
                        } catch (Throwable ignored) {
                        }
                    }
                    throwerFieldResolved = true;
                }
            }
        }
        return throwerField;
    }
}
