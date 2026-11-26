package com.x4yi.automata.world;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import com.mojang.authlib.GameProfile;

import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.IAttributeInstance;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.EnumHand;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.compat.BaublesCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

final class FakePlayerSessionManager {

    private static final UUID DEFAULT_PROFILE_ID = UUID.fromString("6a4c5e9d-1b2a-4f3c-9d8e-7a6b5c4d3e2f");
    private static final String FIXED_PROFILE_NAME = "[Automata]";
    private static final GameProfile DEFAULT_PROFILE = new GameProfile(DEFAULT_PROFILE_ID, FIXED_PROFILE_NAME);
    private static final int MAX_CACHED_OWNER_PROFILES = 256;

    static final EntityEquipmentSlot[] ARMOR_SLOTS = {
            EntityEquipmentSlot.FEET,
            EntityEquipmentSlot.LEGS,
            EntityEquipmentSlot.CHEST,
            EntityEquipmentSlot.HEAD
    };

    private static final Map<UUID, GameProfile> OWNER_PROFILE_CACHE = new ConcurrentHashMap<>();
    private static final ThreadLocal<Integer> REENTRANCY_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final Map<FakePlayer, ItemStack[]> LAST_EQUIPPED_SNAPSHOTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<FakePlayer, UUID> LAST_BOT_UUID =
            Collections.synchronizedMap(new WeakHashMap<>());

    private FakePlayerSessionManager() {}

    static boolean isAutomataFakePlayer(FakePlayer fake) {
        String name = fake.getName();
        return FIXED_PROFILE_NAME.equals(name) || name.startsWith("[Auto:");
    }

    static GameProfile resolveProfile(@Nullable UUID ownerUuid, boolean useOwnerIdentity) {
        if (useOwnerIdentity && ownerUuid != null) {
            GameProfile cached = OWNER_PROFILE_CACHE.get(ownerUuid);
            if (cached != null) {
                return cached;
            }
            if (OWNER_PROFILE_CACHE.size() >= MAX_CACHED_OWNER_PROFILES) {
                OWNER_PROFILE_CACHE.clear();
            }
            UUID derivedUuid = UUID.nameUUIDFromBytes(("automata:fake:" + ownerUuid).getBytes(StandardCharsets.UTF_8));
            String shortTag = ownerUuid.toString().substring(0, 8);
            GameProfile created = new GameProfile(derivedUuid, "[Auto:" + shortTag + "]");
            OWNER_PROFILE_CACHE.put(ownerUuid, created);
            return created;
        }
        return DEFAULT_PROFILE;
    }

    static boolean tryEnterReentrancyGuard() {
        int depth = REENTRANCY_DEPTH.get();
        if (depth > 0) {
            return false;
        }
        REENTRANCY_DEPTH.set(1);
        return true;
    }

    static void exitReentrancyGuard() {
        REENTRANCY_DEPTH.remove();
    }

    static <T> T executeWithGuard(String contextLabel, T fallback, Supplier<T> action) {
        if (!tryEnterReentrancyGuard()) {
            AutomataMod.LOGGER.warn("Skipped reentrant FakePlayer action '{}'", contextLabel);
            return fallback;
        }
        try {
            return action.get();
        } catch (Exception e) {
            AutomataMod.LOGGER.warn("FakePlayer action '{}' failed", contextLabel, e);
            return fallback;
        } finally {
            exitReentrancyGuard();
        }
    }

    static <T> T runGuarded(
            WorldServer world,
            EntityAutomaton automaton,
            String actionName,
            T fallback,
            Function<FakePlayer, T> action) {
        return runGuarded(world, automaton, actionName, fallback, true, action);
    }

    static <T> T runGuarded(
            WorldServer world,
            EntityAutomaton automaton,
            String actionName,
            T fallback,
            boolean drainAuxOnExit,
            Function<FakePlayer, T> action) {
        if (!tryEnterReentrancyGuard()) {
            AutomataMod.LOGGER.warn(
                    "Skipped reentrant FakePlayer action '{} for automaton {} (#{}) at {}'",
                    actionName, automaton.getName(), automaton.getEntityId(), automaton.getPosition());
            return fallback;
        }
        FakePlayer fake = null;
        try {
            fake = acquireSyncedInternal(world, automaton);
            if (!ensureConnection(world, fake)) {
                AutomataMod.LOGGER.warn(
                        "Aborted FakePlayer action '{} for automaton {} (#{})': missing NetHandlerPlayServer",
                        actionName, automaton.getName(), automaton.getEntityId());
                return fallback;
            }
            clearAuxiliaryInventory(fake);
            return action.apply(fake);
        } catch (Exception e) {
            AutomataMod.LOGGER.warn(
                    "FakePlayer action '{} for automaton {} (#{}) at {}' failed",
                    actionName, automaton.getName(), automaton.getEntityId(), automaton.getPosition(), e);
            return fallback;
        } finally {
            if (fake != null) {
                if (drainAuxOnExit) {
                    drainAuxiliaryInventoryToBot(fake, automaton);
                } else {
                    clearAuxiliaryInventory(fake);
                }
                fake.clearActivePotions();
            }
            exitReentrancyGuard();
        }
    }

    private static FakePlayer acquireSyncedInternal(WorldServer world, EntityAutomaton automaton) {
        GameProfile profile = resolveProfile(automaton.getOwnerUuid(), AutomataConfig.useOwnerIdentity);
        FakePlayer fake = FakePlayerFactory.get(world, profile);
        ensureConnection(world, fake);
        fake.world = world;
        fake.interactionManager.setWorld(world);
        if (fake.interactionManager.getGameType() == GameType.NOT_SET
                || fake.interactionManager.getGameType() == GameType.SPECTATOR) {
            fake.interactionManager.setGameType(GameType.SURVIVAL);
        }
        fake.clearActivePotions();
        fake.setPositionAndRotation(automaton.posX, automaton.posY, automaton.posZ, automaton.rotationYaw, automaton.rotationPitch);
        fake.rotationYawHead = automaton.rotationYawHead;
        fake.inventory.currentItem = 0;

        ItemStack[] snapshots;
        boolean botChanged;
        synchronized (LAST_EQUIPPED_SNAPSHOTS) {
            UUID prevBot = LAST_BOT_UUID.put(fake, automaton.getUniqueID());
            botChanged = prevBot != null && !prevBot.equals(automaton.getUniqueID());
            snapshots = LAST_EQUIPPED_SNAPSHOTS.get(fake);
            if (snapshots == null) {
                snapshots = new ItemStack[6];
                Arrays.fill(snapshots, ItemStack.EMPTY);
                LAST_EQUIPPED_SNAPSHOTS.put(fake, snapshots);
            }
            if (botChanged) {
                for (IAttributeInstance attr : fake.getAttributeMap().getAllAttributes()) {
                    attr.removeAllModifiers();
                }
                Arrays.fill(snapshots, ItemStack.EMPTY);
            }
        }

        syncSlotAttribute(fake, snapshots, 0, EntityEquipmentSlot.MAINHAND, automaton.getHeldItemMainhand());
        fake.inventory.mainInventory.set(0, automaton.getHeldItemMainhand());

        syncSlotAttribute(fake, snapshots, 1, EntityEquipmentSlot.OFFHAND, automaton.getHeldItemOffhand());
        fake.inventory.offHandInventory.set(0, automaton.getHeldItemOffhand());

        for (int i = 0; i < ARMOR_SLOTS.length; i++) {
            ItemStack nextArmor = automaton.getItemStackFromSlot(ARMOR_SLOTS[i]);
            syncSlotAttribute(fake, snapshots, 2 + i, ARMOR_SLOTS[i], nextArmor);
            fake.inventory.armorInventory.set(i, nextArmor);
        }

        fake.setSneaking(automaton.isSneaking());
        fake.setSprinting(automaton.isSprinting());
        fake.fallDistance = automaton.fallDistance;
        fake.motionX = automaton.motionX;
        fake.motionY = automaton.motionY;
        fake.motionZ = automaton.motionZ;
        fake.onGround = automaton.onGround;
        IAttributeInstance maxHpAttr = fake.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH);
        IAttributeInstance botMaxHpAttr = automaton.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH);
        if (maxHpAttr != null && botMaxHpAttr != null) {
            maxHpAttr.setBaseValue(botMaxHpAttr.getBaseValue());
        }
        fake.setHealth(Math.max(0.0F, Math.min(automaton.getHealth(), fake.getMaxHealth())));
        fake.setAbsorptionAmount(automaton.getAbsorptionAmount());
        BaublesCompat.syncToFakePlayer(automaton.getInventory(), fake);
        return fake;
    }

    private static void syncSlotAttribute(
            FakePlayer fake,
            ItemStack[] snapshots,
            int idx,
            EntityEquipmentSlot slot,
            ItemStack next) {
        ItemStack prev = snapshots[idx];
        if (!ItemStack.areItemStacksEqual(prev, next)) {
            if (!prev.isEmpty()) {
                fake.getAttributeMap().removeAttributeModifiers(prev.getAttributeModifiers(slot));
            }
            if (!next.isEmpty()) {
                fake.getAttributeMap().applyAttributeModifiers(next.getAttributeModifiers(slot));
            }
            snapshots[idx] = next.isEmpty() ? ItemStack.EMPTY : next.copy();
        }
    }

    static void syncEquipmentBack(FakePlayer fake, EntityAutomaton automaton) {
        ItemStack fakeMain = fake.inventory.mainInventory.get(0);
        if (automaton.getHeldItemMainhand() != fakeMain) {
            automaton.setHeldItem(EnumHand.MAIN_HAND, fakeMain);
        }
        ItemStack fakeOff = fake.inventory.offHandInventory.get(0);
        if (automaton.getHeldItemOffhand() != fakeOff) {
            automaton.setHeldItem(EnumHand.OFF_HAND, fakeOff);
        }
        for (int i = 0; i < ARMOR_SLOTS.length; i++) {
            ItemStack fakeArmor = fake.inventory.armorInventory.get(i);
            if (automaton.getItemStackFromSlot(ARMOR_SLOTS[i]) != fakeArmor) {
                automaton.setItemStackToSlot(ARMOR_SLOTS[i], fakeArmor);
            }
        }
    }

    static void clearAuxiliaryInventory(FakePlayer fake) {
        for (int s = 1; s < fake.inventory.mainInventory.size(); s++) {
            fake.inventory.mainInventory.set(s, ItemStack.EMPTY);
        }
    }

    static void drainAuxiliaryInventoryToBot(FakePlayer fake, EntityAutomaton automaton) {
        IItemHandlerModifiable inv = automaton.getInventory().getCombinedInventory();
        for (int s = 1; s < fake.inventory.mainInventory.size(); s++) {
            ItemStack extra = fake.inventory.mainInventory.get(s);
            if (!extra.isEmpty()) {
                fake.inventory.mainInventory.set(s, ItemStack.EMPTY);
                ItemStack rem = ItemHandlerHelper.insertItemStacked(inv, extra.copy(), false);
                if (!rem.isEmpty()) {
                    automaton.entityDropItem(rem, 0.0F);
                }
            }
        }
    }

    static boolean ensureConnection(WorldServer world, FakePlayer fake) {
        if (fake.connection != null) {
            return true;
        }
        MinecraftServer server = world.getMinecraftServer();
        if (server == null) {
            return false;
        }
        fake.connection = new NoOpNetHandler(server, fake);
        return true;
    }

    static void clearAll() {
        OWNER_PROFILE_CACHE.clear();
        synchronized (LAST_EQUIPPED_SNAPSHOTS) {
            LAST_EQUIPPED_SNAPSHOTS.clear();
            LAST_BOT_UUID.clear();
        }
    }

    static void onWorldUnload(WorldServer world) {
        synchronized (LAST_EQUIPPED_SNAPSHOTS) {
            Iterator<Map.Entry<FakePlayer, ItemStack[]>> it = LAST_EQUIPPED_SNAPSHOTS.entrySet().iterator();
            while (it.hasNext()) {
                FakePlayer fake = it.next().getKey();
                if (fake == null || fake.world == world) {
                    it.remove();
                    if (fake != null) {
                        LAST_BOT_UUID.remove(fake);
                    }
                }
            }
        }
    }

    private static final class NoOpNetHandler extends NetHandlerPlayServer {

        NoOpNetHandler(MinecraftServer server, FakePlayer player) {
            super(server, new NetworkManager(EnumPacketDirection.SERVERBOUND), player);
        }

        @Override
        public void sendPacket(Packet<?> packetIn) {
        }

        @Override
        public void disconnect(ITextComponent textComponent) {
        }

        @Override
        public void update() {
        }
    }
}
