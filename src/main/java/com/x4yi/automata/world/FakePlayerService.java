package com.x4yi.automata.world;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import com.mojang.authlib.GameProfile;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.items.IItemHandlerModifiable;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.ai.jobs.JobBlockSupport;
import com.x4yi.automata.api.event.BotAttackEvent;
import com.x4yi.automata.api.event.BotBreakBlockEvent;
import com.x4yi.automata.compat.BaublesCompat;
import com.x4yi.automata.compat.SrpCompat;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.WorldCacheManager;

@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID)
public final class FakePlayerService {

    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public static void handleWorldUnloadEvent(net.minecraftforge.event.world.WorldEvent.Unload event) {
        if (event.getWorld() instanceof WorldServer ws && !ws.isRemote) {
            onWorldUnload(ws);
        }
    }

    private static final int BIT_ON_UPDATE = 1;
    private static final int BIT_ON_ARMOR_TICK = 2;

    private static final Map<Class<?>, Integer> ITEM_TICK_LOGIC_CACHE = new ConcurrentHashMap<>(128);
    private static volatile boolean loggedSwingReflectionFailure;
    @Nullable
    private static Field ticksSinceLastSwingField;
    private static boolean swingFieldResolved;

    private FakePlayerService() {}

    public static boolean isAutomataFakePlayer(FakePlayer fake) {
        return FakePlayerSessionManager.isAutomataFakePlayer(fake);
    }

    static GameProfile resolveProfile(@Nullable UUID ownerUuid, boolean useOwnerIdentity) {
        return FakePlayerSessionManager.resolveProfile(ownerUuid, useOwnerIdentity);
    }

    static boolean tryEnterReentrancyGuard() {
        return FakePlayerSessionManager.tryEnterReentrancyGuard();
    }

    static void exitReentrancyGuard() {
        FakePlayerSessionManager.exitReentrancyGuard();
    }

    static <T> T executeWithGuard(String contextLabel, T fallback, Supplier<T> action) {
        return FakePlayerSessionManager.executeWithGuard(contextLabel, fallback, action);
    }

    public static void clearCaches() {
        FakePlayerSessionManager.clearAll();
        ITEM_TICK_LOGIC_CACHE.clear();
    }

    public static void onWorldUnload(WorldServer world) {
        FakePlayerSessionManager.onWorldUnload(world);
    }

    private static int resolveTickMask(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        Class<?> cls = stack.getItem().getClass();
        Integer cached = ITEM_TICK_LOGIC_CACHE.get(cls);
        if (cached != null) {
            return cached;
        }
        int mask = 0;
        if (hasMethodOverride(cls, "onUpdate", ItemStack.class, World.class, Entity.class, int.class, boolean.class)
                || hasMethodOverride(cls, "func_77663_a", ItemStack.class, World.class, Entity.class, int.class, boolean.class)) {
            mask |= BIT_ON_UPDATE;
        }
        if (hasMethodOverride(cls, "onArmorTick", World.class, EntityPlayer.class, ItemStack.class)) {
            mask |= BIT_ON_ARMOR_TICK;
        }
        ITEM_TICK_LOGIC_CACHE.putIfAbsent(cls, mask);
        return mask;
    }

    private static boolean hasCustomItemTickLogic(ItemStack stack, boolean isArmor) {
        int mask = resolveTickMask(stack);
        return isArmor ? (mask & (BIT_ON_UPDATE | BIT_ON_ARMOR_TICK)) != 0 : (mask & BIT_ON_UPDATE) != 0;
    }

    private static boolean hasMethodOverride(Class<?> cls, String name, Class<?>... params) {
        try {
            Method m = cls.getMethod(name, params);
            return m.getDeclaringClass() != Item.class;
        } catch (NoSuchMethodException ignored) {
            return false;
        }
    }

    public static boolean isBlockProtectedForBot(WorldServer world, EntityAutomaton automaton, BlockPos pos) {
        return FakePlayerSessionManager.runGuarded(world, automaton, "isBlockProtected", Boolean.TRUE, false, fake -> {
            MinecraftServer server = world.getMinecraftServer();
            return server != null && server.isBlockProtected(world, pos, fake);
        });
    }

    public static float getBlockBreakDelta(WorldServer world, EntityAutomaton automaton, IBlockState state, BlockPos pos) {
        return FakePlayerSessionManager.runGuarded(world, automaton, "getBlockBreakDelta", 0.0F, false,
                fake -> state.getPlayerRelativeBlockHardness(fake, world, pos));
    }

    public static void tickEquippedItemEffects(WorldServer world, EntityAutomaton automaton) {
        ItemStack main = automaton.getHeldItemMainhand();
        ItemStack off = automaton.getHeldItemOffhand();
        boolean hasBaubles = BaublesCompat.isLoaded() && BaublesCompat.hasAnyWornBauble(automaton.getInventory());
        boolean needsTick = hasBaubles || hasCustomItemTickLogic(main, false) || hasCustomItemTickLogic(off, false);
        if (!needsTick) {
            for (EntityEquipmentSlot slot : FakePlayerSessionManager.ARMOR_SLOTS) {
                if (hasCustomItemTickLogic(automaton.getItemStackFromSlot(slot), true)) {
                    needsTick = true;
                    break;
                }
            }
        }
        if (!needsTick) {
            return;
        }
        FakePlayerSessionManager.runGuarded(world, automaton, "tickEquippedItemEffects", null, true, fake -> {
            fake.clearActivePotions();
            float prevHealth = fake.getHealth();
            float prevAbsorption = fake.getAbsorptionAmount();
            ItemStack syncedMain = fake.inventory.mainInventory.get(0);
            if (hasCustomItemTickLogic(syncedMain, false)) {
                syncedMain.getItem().onUpdate(syncedMain, world, fake, 0, true);
            }
            ItemStack syncedOff = fake.inventory.offHandInventory.get(0);
            if (hasCustomItemTickLogic(syncedOff, false)) {
                syncedOff.getItem().onUpdate(syncedOff, world, fake, 40, false);
            }
            for (int i = 0; i < FakePlayerSessionManager.ARMOR_SLOTS.length; i++) {
                ItemStack armor = fake.inventory.armorInventory.get(i);
                if (hasCustomItemTickLogic(armor, true)) {
                    armor.getItem().onArmorTick(world, fake, armor);
                }
            }
            BaublesCompat.tickWornBaubles(automaton.getInventory(), fake);
            BaublesCompat.syncFromFakePlayer(automaton.getInventory(), fake);
            syncVitalsAndPotionsBack(fake, automaton, prevHealth, prevAbsorption);
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            return null;
        });
    }

    private static void syncVitalsAndPotionsBack(
            FakePlayer fake,
            EntityAutomaton automaton,
            float prevHealth,
            float prevAbsorption) {
        if (fake.getHealth() > prevHealth) {
            automaton.heal(fake.getHealth() - prevHealth);
        }
        if (fake.getAbsorptionAmount() > prevAbsorption) {
            automaton.setAbsorptionAmount(fake.getAbsorptionAmount());
        }
        for (PotionEffect effect : fake.getActivePotionEffects()) {
            if (effect != null) {
                automaton.addPotionEffect(new PotionEffect(effect));
            }
        }
        fake.clearActivePotions();
    }

    public static float runBaublesHurtEvent(
            WorldServer world,
            EntityAutomaton automaton,
            DamageSource source,
            float amount) {
        return FakePlayerSessionManager.runGuarded(world, automaton, "forwardHurtToBaubles", amount, true, fake -> {
            fake.clearActivePotions();
            ItemStack[] savedArmor = new ItemStack[FakePlayerSessionManager.ARMOR_SLOTS.length];
            for (int i = 0; i < savedArmor.length; i++) {
                savedArmor[i] = fake.inventory.armorInventory.get(i);
                fake.inventory.armorInventory.set(i, ItemStack.EMPTY);
            }
            float prevHealth = fake.getHealth();
            float prevAbsorption = fake.getAbsorptionAmount();
            try {
                LivingHurtEvent event = new LivingHurtEvent(fake, source, amount);
                boolean cancelled = MinecraftForge.EVENT_BUS.post(event);
                BaublesCompat.syncFromFakePlayer(automaton.getInventory(), fake);
                syncVitalsAndPotionsBack(fake, automaton, prevHealth, prevAbsorption);
                return cancelled ? 0.0F : Math.max(0.0F, event.getAmount());
            } finally {
                for (int i = 0; i < savedArmor.length; i++) {
                    fake.inventory.armorInventory.set(i, savedArmor[i]);
                }
            }
        });
    }

    public static void invokeBaubleLifecycle(
            WorldServer world,
            EntityAutomaton automaton,
            Consumer<FakePlayer> callback) {
        invokeBaubleLifecycle(world, automaton, true, callback);
    }

    public static void invokeBaubleLifecycle(
            WorldServer world,
            EntityAutomaton automaton,
            boolean syncBaublesBack,
            Consumer<FakePlayer> callback) {
        FakePlayerSessionManager.runGuarded(world, automaton, "baubleLifecycle", null, true, fake -> {
            fake.clearActivePotions();
            float prevHealth = fake.getHealth();
            float prevAbsorption = fake.getAbsorptionAmount();
            callback.accept(fake);
            if (syncBaublesBack) {
                BaublesCompat.syncFromFakePlayer(automaton.getInventory(), fake);
            }
            syncVitalsAndPotionsBack(fake, automaton, prevHealth, prevAbsorption);
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            return null;
        });
    }

    public static boolean queryCanEquipBauble(
            WorldServer world,
            EntityAutomaton automaton,
            Predicate<FakePlayer> check) {
        return FakePlayerSessionManager.runGuarded(world, automaton, "canEquipBauble", Boolean.FALSE, false, check::test);
    }

    public static boolean queryCanUnequipBauble(
            WorldServer world,
            EntityAutomaton automaton,
            Predicate<FakePlayer> check) {
        return FakePlayerSessionManager.runGuarded(world, automaton, "canUnequipBauble", Boolean.TRUE, false, check::test);
    }

    public static float processSrpArmorAdaptation(
            WorldServer world,
            EntityAutomaton automaton,
            DamageSource source,
            float amount) {
        if (amount <= 0.0F || source == null) {
            return amount;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "processSrpArmorAdaptation", amount, false, fake -> {
            float adapted = SrpCompat.applyPlayerArmorAdaptation(fake, amount, source);
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            return adapted;
        });
    }

    public static boolean tryBreakBlock(WorldServer world, EntityAutomaton automaton, BlockPos pos) {
        if (!world.isBlockLoaded(pos) || world.isAirBlock(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        if (state.getBlockHardness(world, pos) < 0.0F || JobBlockSupport.isBlockBlacklisted(state)) {
            return false;
        }
        if (MinecraftForge.EVENT_BUS.post(new BotBreakBlockEvent(automaton, world, pos, state))) {
            return false;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "tryBreakBlock", Boolean.FALSE, true, fake -> {
            boolean harvested = fake.interactionManager.tryHarvestBlock(pos);
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            if (harvested) {
                WorldCacheManager.invalidateBlock(world, pos);
            }
            return harvested;
        });
    }

    public static EnumActionResult tryUseItemOnBlock(
            WorldServer world,
            EntityAutomaton automaton,
            EnumHand hand,
            BlockPos pos,
            EnumFacing facing,
            float hitX,
            float hitY,
            float hitZ) {
        return tryUseItemOnBlock(world, automaton, hand, pos, facing, hitX, hitY, hitZ, false);
    }

    public static EnumActionResult tryUseItemOnBlock(
            WorldServer world,
            EntityAutomaton automaton,
            EnumHand hand,
            BlockPos pos,
            EnumFacing facing,
            float hitX,
            float hitY,
            float hitZ,
            boolean ignoreSelfCollision) {
        if (!world.isBlockLoaded(pos)) {
            return EnumActionResult.FAIL;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "tryUseItemOnBlock", EnumActionResult.FAIL, true, fake -> {
            ItemStack stack = fake.getHeldItem(hand);
            boolean prevPrevent = automaton.preventEntitySpawning;
            if (ignoreSelfCollision) {
                automaton.preventEntitySpawning = false;
            }
            EnumActionResult result;
            try {
                result = fake.interactionManager.processRightClickBlock(
                        fake, world, stack, hand, pos, facing, hitX, hitY, hitZ);
            } finally {
                automaton.preventEntitySpawning = prevPrevent;
            }
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            if (result == EnumActionResult.SUCCESS) {
                WorldCacheManager.invalidateBlock(world, pos.offset(facing));
            }
            return result;
        });
    }

    public static void attackEntity(WorldServer world, EntityAutomaton automaton, @Nullable Entity target) {
        if (target == null || target.isDead) {
            return;
        }
        if (MinecraftForge.EVENT_BUS.post(new BotAttackEvent(automaton, world, target))) {
            return;
        }
        FakePlayerSessionManager.runGuarded(world, automaton, "attackEntity", null, true, fake -> {
            boolean isCrit = !automaton.onGround && automaton.fallDistance > 0.0F;
            fake.setSprinting(!isCrit && automaton.isSprinting());
            applyAttackCooldownTicks(fake, automaton.getTicksSinceLastAttack());
            fake.attackTargetEntityWithCurrentItem(target);
            EntityLivingBase livingTarget = null;
            if (target instanceof EntityLivingBase directLiving) {
                livingTarget = directLiving;
            } else if (target instanceof net.minecraft.entity.MultiPartEntityPart part
                    && part.parent instanceof EntityLivingBase parentLiving) {
                livingTarget = parentLiving;
            }
            if (livingTarget != null) {
                if (livingTarget.getRevengeTarget() == fake) {
                    livingTarget.setRevengeTarget(automaton);
                }
                if (livingTarget instanceof EntityLiving mob && mob.getAttackTarget() == fake) {
                    mob.setAttackTarget(automaton);
                }
            }
            automaton.resetAttackCooldown();
            FakePlayerSessionManager.syncEquipmentBack(fake, automaton);
            return null;
        });
    }

    public static ItemStack consumeFoodLikePlayer(WorldServer world, EntityAutomaton automaton, ItemStack foodStack) {
        if (foodStack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        return FakePlayerSessionManager.runGuarded(world, automaton, "consumeFoodLikePlayer", foodStack, true, fake -> {
            fake.clearActivePotions();
            Set<Potion> initialPotions = new HashSet<>();
            for (PotionEffect effect : automaton.getActivePotionEffects()) {
                if (effect != null) {
                    initialPotions.add(effect.getPotion());
                    fake.addPotionEffect(new PotionEffect(effect));
                }
            }
            float prevHealth = automaton.getHealth();
            fake.setHealth(prevHealth);
            NBTTagCompound foodNbt = new NBTTagCompound();
            fake.getFoodStats().writeNBT(foodNbt);
            foodNbt.setInteger("foodLevel", Math.round(automaton.getHunger()));
            foodNbt.setFloat("foodSaturationLevel", automaton.getSaturation());
            fake.getFoodStats().readNBT(foodNbt);

            ItemStack result = foodStack.onItemUseFinish(world, fake);

            automaton.setHunger(fake.getFoodStats().getFoodLevel());
            automaton.setSaturation(fake.getFoodStats().getSaturationLevel());
            if (fake.getHealth() > prevHealth) {
                automaton.heal(fake.getHealth() - prevHealth);
            }
            Set<Potion> remainingOnFake = new HashSet<>();
            for (PotionEffect effect : fake.getActivePotionEffects()) {
                if (effect != null) {
                    remainingOnFake.add(effect.getPotion());
                    automaton.addPotionEffect(new PotionEffect(effect));
                }
            }
            for (Potion removed : initialPotions) {
                if (!remainingOnFake.contains(removed)) {
                    automaton.removePotionEffect(removed);
                }
            }
            fake.clearActivePotions();
            return result;
        });
    }

    public static boolean releaseBowShot(
            WorldServer world,
            EntityAutomaton automaton,
            IItemHandlerModifiable inv,
            int arrowSlot,
            int chargeTicks) {
        return FakePlayerProjectileBridge.releaseBowShot(world, automaton, inv, arrowSlot, chargeTicks);
    }

    public static boolean fireOrLoadCrossbow(
            WorldServer world,
            EntityAutomaton automaton,
            IItemHandlerModifiable inv,
            int boltSlot,
            int chargeTicks) {
        return FakePlayerProjectileBridge.fireOrLoadCrossbow(world, automaton, inv, boltSlot, chargeTicks);
    }

    public static boolean pickupThrownProjectileAsFakePlayer(
            WorldServer world,
            EntityAutomaton automaton,
            net.minecraft.entity.projectile.EntityArrow thrown) {
        return FakePlayerProjectileBridge.pickupThrownProjectileAsFakePlayer(world, automaton, thrown);
    }

    @Nullable
    private static Field getSwingField() {
        if (!swingFieldResolved) {
            swingFieldResolved = true;
            for (String name : new String[] {"ticksSinceLastSwing", "field_184617_aD"}) {
                try {
                    Field field = EntityLivingBase.class.getDeclaredField(name);
                    field.setAccessible(true);
                    ticksSinceLastSwingField = field;
                    return field;
                } catch (NoSuchFieldException ignored) {
                } catch (Throwable t) {
                    logSwingReflectionFailureOnce(t);
                    return null;
                }
            }
            logSwingReflectionFailureOnce(new NoSuchFieldException("ticksSinceLastSwing / field_184617_aD"));
        }
        return ticksSinceLastSwingField;
    }

    private static void logSwingReflectionFailureOnce(Throwable cause) {
        if (!loggedSwingReflectionFailure) {
            loggedSwingReflectionFailure = true;
            AutomataMod.LOGGER.warn("Failed to access EntityLivingBase.ticksSinceLastSwing; FakePlayer attack cooldown sync disabled", cause);
        }
    }

    private static void applyAttackCooldownTicks(FakePlayer fake, int ticks) {
        Field field = getSwingField();
        if (field == null) {
            return;
        }
        try {
            field.setInt(fake, ticks);
        } catch (IllegalAccessException e) {
            logSwingReflectionFailureOnce(e);
        }
    }
}
