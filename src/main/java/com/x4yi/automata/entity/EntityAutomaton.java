
package com.x4yi.automata.entity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nullable;

import com.google.common.base.Optional;

import net.minecraft.block.material.Material;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.IEntityLivingData;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.ai.EntityAILookIdle;
import net.minecraft.entity.ai.EntityAISwimming;
import net.minecraft.entity.ai.EntityAIWanderAvoidWater;
import net.minecraft.entity.ai.EntityAIWatchClosest;
import net.minecraft.entity.ai.EntityMoveHelper;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.ai.AutomatonBrain;
import com.x4yi.automata.api.AutomatonBuiltInJobs;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.BudgetedTickScheduler;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.gui.AutomatonGuiHandler;
import com.x4yi.automata.inventory.AutomatonInventory;
import com.x4yi.automata.item.ItemAutomaStaff;
import com.x4yi.automata.movement.HumanMovementController;
import com.x4yi.automata.world.AutomatonChunkLoader;
import com.x4yi.automata.world.FakePlayerService;

public class EntityAutomaton extends EntityCreature {

    public static final float MAX_HUNGER = 20.0F;

    public static final byte NEEDED_TOOL_NONE = 0;
    public static final byte NEEDED_TOOL_PICKAXE = 1;
    public static final byte NEEDED_TOOL_AXE = 2;
    public static final byte NEEDED_TOOL_SHOVEL = 3;
    public static final byte NEEDED_TOOL_HOE = 4;
    public static final byte NEEDED_TOOL_SWORD = 5;

    private static final float STANDING_WIDTH = 0.6F;
    private static final float STANDING_HEIGHT = 1.8F;
    private static final float SWIMMING_WIDTH = 0.6F;
    private static final float SWIMMING_HEIGHT = 0.6F;
    private static final float DOWNED_WIDTH = 1.2F;
    private static final float DOWNED_HEIGHT = 0.5F;
    private static final int SWIMMING_FLAG = 4;

    private static final DataParameter<Optional<UUID>> OWNER_UUID =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.OPTIONAL_UNIQUE_ID);
    private static final DataParameter<Boolean> DOWNED =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.BOOLEAN);
    private static final DataParameter<String> SKIN_NAME =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.STRING);
    private static final DataParameter<Boolean> SLIM_MODEL =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.BOOLEAN);
    private static final DataParameter<Float> HUNGER =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.FLOAT);
    private static final DataParameter<Float> SATURATION =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.FLOAT);
    private static final DataParameter<Byte> NEEDED_TOOL =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.BYTE);
    private static final DataParameter<Boolean> FLIGHT_ACTIVE =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.BOOLEAN);
    private static final DataParameter<Boolean> FLIGHT_HOVER =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.BOOLEAN);
    private static final DataParameter<ItemStack> FLIGHT_ITEM =
            EntityDataManager.createKey(EntityAutomaton.class, DataSerializers.ITEM_STACK);

    private final AutomatonInventory inventory = new AutomatonInventory(this);
    private final AutomatonChunkLoader chunkLoader = new AutomatonChunkLoader(this);
    private final HumanMovementController movementController = new HumanMovementController(this);
    private final com.x4yi.automata.movement.FlightController flightController =
            new com.x4yi.automata.movement.FlightController();
    private final AutomatonTaskConfig taskConfig = new AutomatonTaskConfig();
    private final AutomatonBrain brain = new AutomatonBrain(this);
    private final AutomatonEatingController eatingController = new AutomatonEatingController();

    private boolean forceTerminating;
    private boolean terminated;
    private boolean readingNbt;
    private int hungerTickCounter;
    private int ticksSinceLastAttack = 20;
    private int reviveGraceUntilTick = -1;
    private long activeThrownProjectileUntilTick;
    private long lastOffhandThreatTick = Long.MIN_VALUE;

    public EntityAutomaton(World worldIn) {
        super(worldIn);
        enablePersistence();
        updatePoseHitbox(false);
        setCanPickUpLoot(true);
        this.moveHelper = new EntityMoveHelper(this) {
            @Override
            public void onUpdateMoveHelper() {
                if (movementController.hasActivePath()
                        || movementController.isDirectControlActive()
                        || isFlightActive()
                        || flightController.isFlightOrGlideActive()) {
                    action = Action.WAIT;
                    return;
                }
                super.onUpdateMoveHelper();
            }
        };
    }

    @Override
    public void move(net.minecraft.entity.MoverType type, double x, double y, double z) {
        if (type == net.minecraft.entity.MoverType.SELF && onGround && !noClip && isSneaking()) {
            double step = 0.05D;
            while (x != 0.0D && world.getCollisionBoxes(this, getEntityBoundingBox().offset(x, -stepHeight, 0.0D)).isEmpty()) {
                if (x < step && x >= -step) {
                    x = 0.0D;
                } else if (x > 0.0D) {
                    x -= step;
                } else {
                    x += step;
                }
            }
            while (z != 0.0D && world.getCollisionBoxes(this, getEntityBoundingBox().offset(0.0D, -stepHeight, z)).isEmpty()) {
                if (z < step && z >= -step) {
                    z = 0.0D;
                } else if (z > 0.0D) {
                    z -= step;
                } else {
                    z += step;
                }
            }
            while (x != 0.0D && z != 0.0D
                    && world.getCollisionBoxes(this, getEntityBoundingBox().offset(x, -stepHeight, z)).isEmpty()) {
                if (x < step && x >= -step) {
                    x = 0.0D;
                } else if (x > 0.0D) {
                    x -= step;
                } else {
                    x += step;
                }
                if (z < step && z >= -step) {
                    z = 0.0D;
                } else if (z > 0.0D) {
                    z -= step;
                } else {
                    z += step;
                }
            }
        }
        super.move(type, x, y, z);
    }

    private float swimAnimation;
    private float prevSwimAnimation;
    private boolean surfacingForAir;
    private boolean changingDimension;
    private boolean inventoryDropped;
    private long lastAquaticCombatTick = Long.MIN_VALUE;

    public boolean isSurfacingForAir() {
        return surfacingForAir;
    }

    public void setSurfacingForAir(boolean surfacingForAir) {
        this.surfacingForAir = surfacingForAir;
    }

    public void markAquaticCombatTick(long worldTick) {
        this.lastAquaticCombatTick = worldTick;
    }

    public boolean isInActiveAquaticCombat() {
        return world != null && lastAquaticCombatTick != Long.MIN_VALUE
                && (world.getTotalWorldTime() - lastAquaticCombatTick) <= 4L;
    }

    @Override
    public float getEyeHeight() {
        if (isDowned()) {
            return 0.35F;
        }
        if (isSwimming()) {
            return 0.4F;
        }
        return isSneaking() ? 1.54F : 1.62F;
    }

    public boolean isSwimming() {
        return getFlag(SWIMMING_FLAG);
    }

    public void setSwimming(boolean swimming) {
        setFlag(SWIMMING_FLAG, swimming);
    }

    public float getSwimAnimation(float partialTicks) {
        return prevSwimAnimation + (swimAnimation - prevSwimAnimation) * partialTicks;
    }

    static float stepSwimAnimation(float current, boolean swimming) {
        return MathHelper.clamp(current + (swimming ? 0.09F : -0.09F), 0.0F, 1.0F);
    }

    private int maxObservedAir = com.x4yi.automata.movement.AquaticMotionPolicy.DEFAULT_MAX_AIR;
    private long cachedWaterColTick = Long.MIN_VALUE;
    private int cachedWaterColX = Integer.MIN_VALUE;
    private int cachedWaterColY = Integer.MIN_VALUE;
    private int cachedWaterColZ = Integer.MIN_VALUE;
    @Nullable
    private com.x4yi.automata.movement.AquaticMotionPolicy.WaterColumnInfo cachedWaterColumn;
    @Nullable
    private BlockPos cachedAirEscapeSpot;
    private long cachedAirEscapeTick = Long.MIN_VALUE;

    public int getMaxObservedAir() {
        int current = getAir();
        if (current > maxObservedAir) {
            maxObservedAir = current;
        }
        return maxObservedAir;
    }

    public com.x4yi.automata.movement.AquaticMotionPolicy.WaterColumnInfo getCachedWaterColumn() {
        long now = world != null ? world.getTotalWorldTime() : 0L;
        int bx = MathHelper.floor(posX);
        int by = MathHelper.floor(posY);
        int bz = MathHelper.floor(posZ);
        if (cachedWaterColumn != null
                && cachedWaterColTick == now
                && cachedWaterColX == bx
                && cachedWaterColY == by
                && cachedWaterColZ == bz) {
            return cachedWaterColumn;
        }
        com.x4yi.automata.movement.AquaticMotionPolicy.WaterColumnInfo sampled =
                com.x4yi.automata.movement.AquaticMotionPolicy.sampleWaterColumn(world, posX, posY, posZ, getEyeHeight());
        cachedWaterColumn = sampled;
        cachedWaterColTick = now;
        cachedWaterColX = bx;
        cachedWaterColY = by;
        cachedWaterColZ = bz;
        return sampled;
    }

    @Nullable
    public BlockPos getCachedAirEscapeSpot(long now, long ttlTicks) {
        if (cachedAirEscapeSpot != null && cachedAirEscapeTick != Long.MIN_VALUE && (now - cachedAirEscapeTick) < ttlTicks) {
            return cachedAirEscapeSpot;
        }
        return null;
    }

    public void cacheAirEscapeSpot(@Nullable BlockPos pos, long now) {
        this.cachedAirEscapeSpot = pos == null ? null : pos.toImmutable();
        this.cachedAirEscapeTick = now;
    }

    public boolean canStandUpFromSwim() {
        if (world == null) {
            return true;
        }
        double halfW = Math.max(0.1D, STANDING_WIDTH * 0.5D - 1.0E-4D);
        AxisAlignedBB standingBox = new AxisAlignedBB(
                posX - halfW,
                posY,
                posZ - halfW,
                posX + halfW,
                posY + STANDING_HEIGHT,
                posZ + halfW);
        return world.getCollisionBoxes(this, standingBox).isEmpty();
    }

    public boolean hasUnderwaterObjective() {
        if (brain == null || world == null) {
            return false;
        }
        if (isInActiveAquaticCombat()) {
            return true;
        }
        BlockPos goal = brain.getContext().getActiveGoal();
        if (goal != null && (goal.getY() < posY - 0.3D
                || world.getBlockState(goal).getMaterial() == Material.WATER)) {
            return true;
        }
        int targetId = brain.getContext().getCombatTacticsState().activeTargetId;
        if (targetId >= 0) {
            net.minecraft.entity.Entity target = world.getEntityByID(targetId);
            if (target != null && target.isEntityAlive()
                    && (target.isInWater() || target.posY < posY - 0.3D)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isAquaAcrobaticsLoaded() {
        return com.x4yi.automata.compat.AquaAcrobaticsCompat.isLoaded();
    }

    protected void updateSwimming() {
        if (world == null || world.isRemote) {
            updatePoseHitbox(isDowned());
            return;
        }
        boolean miningActive = brain != null && brain.getContext().getMiningController().isMining();
        com.x4yi.automata.movement.SwimController.updateAirHysteresis(this, miningActive);
        boolean aquaLoaded = com.x4yi.automata.compat.AquaAcrobaticsCompat.isLoaded();
        if (!aquaLoaded) {
            if (isSwimming()) {
                setSwimming(false);
            }
            updatePoseHitbox(isDowned());
            return;
        }
        double waterDepth = 0.0D;
        boolean hasCeilingAbove = false;
        if (isInWater()) {
            com.x4yi.automata.movement.AquaticMotionPolicy.WaterColumnInfo col = getCachedWaterColumn();
            waterDepth = col.depth();
            hasCeilingAbove = col.hasCeilingAbove();
        }
        boolean swimDesired = isSprinting() || hasUnderwaterObjective();
        boolean shouldSwim = com.x4yi.automata.movement.AquaticMotionPolicy.shouldSwimPose(
                true,
                isSwimming(),
                isInWater(),
                isInsideOfMaterial(Material.WATER),
                waterDepth,
                swimDesired,
                surfacingForAir,
                hasCeilingAbove,
                canStandUpFromSwim(),
                isDowned(),
                isRiding(),
                isFlightActive());
        if (shouldSwim != isSwimming()) {
            setSwimming(shouldSwim);
        }
        updatePoseHitbox(isDowned());
    }

    @Override
    protected void entityInit() {
        super.entityInit();
        dataManager.register(OWNER_UUID, Optional.absent());
        dataManager.register(DOWNED, false);
        dataManager.register(SKIN_NAME, "");
        dataManager.register(SLIM_MODEL, rand.nextBoolean());
        dataManager.register(HUNGER, MAX_HUNGER);
        dataManager.register(SATURATION, 5.0F);
        dataManager.register(NEEDED_TOOL, NEEDED_TOOL_NONE);
        dataManager.register(FLIGHT_ACTIVE, false);
        dataManager.register(FLIGHT_HOVER, false);
        dataManager.register(FLIGHT_ITEM, ItemStack.EMPTY);
    }

    @Override
    public void notifyDataManagerChange(DataParameter<?> key) {
        super.notifyDataManagerChange(key);
        if (DOWNED.equals(key) || FLAGS.equals(key)) {
            updatePoseHitbox(isDowned());
        }
    }

    public void updatePoseHitbox(boolean downed) {
        if (downed) {
            setSize(DOWNED_WIDTH, DOWNED_HEIGHT);
        } else if (isSwimming()) {
            setSize(SWIMMING_WIDTH, SWIMMING_HEIGHT);
        } else {
            setSize(STANDING_WIDTH, STANDING_HEIGHT);
        }
    }

    public byte getNeededTool() {
        return dataManager.get(NEEDED_TOOL);
    }

    public void setNeededTool(byte toolType) {
        dataManager.set(NEEDED_TOOL, toolType);
    }

    public void clearNeededTool() {
        if (getNeededTool() != NEEDED_TOOL_NONE) {
            dataManager.set(NEEDED_TOOL, NEEDED_TOOL_NONE);
        }
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(20.0D);
        getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.10D);
        getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(32.0D);
        getAttributeMap().registerAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).setBaseValue(2.0D);
    }

    @Override
    protected void initEntityAI() {
        tasks.addTask(0, new EntityAISwimming(this) {
            @Override
            public boolean shouldExecute() {
                return com.x4yi.automata.movement.SwimController.shouldUseVanillaFloatAI(EntityAutomaton.this)
                        && super.shouldExecute();
            }

            @Override
            public boolean shouldContinueExecuting() {
                return com.x4yi.automata.movement.SwimController.shouldUseVanillaFloatAI(EntityAutomaton.this)
                        && super.shouldContinueExecuting();
            }
        });
        tasks.addTask(5, new EntityAIWanderAvoidWater(this, 0.8D) {
            @Override
            public boolean shouldExecute() {
                return getOwnerUuid() == null
                        && onGround
                        && !isFlightActive()
                        && !flightController.isFlightOrGlideActive()
                        && super.shouldExecute();
            }

            @Override
            public boolean shouldContinueExecuting() {
                return !isFlightActive()
                        && !flightController.isFlightOrGlideActive()
                        && super.shouldContinueExecuting();
            }
        });
        tasks.addTask(6, new EntityAIWatchClosest(this, EntityPlayer.class, 8.0F) {
            @Override
            public boolean shouldExecute() {
                return canIdleLook() && super.shouldExecute();
            }

            @Override
            public boolean shouldContinueExecuting() {
                return canIdleLook() && super.shouldContinueExecuting();
            }
        });
        tasks.addTask(7, new EntityAILookIdle(this) {
            @Override
            public boolean shouldExecute() {
                return canIdleLook() && super.shouldExecute();
            }

            @Override
            public boolean shouldContinueExecuting() {
                return canIdleLook() && super.shouldContinueExecuting();
            }
        });
    }

    private boolean canIdleLook() {
        return !isDowned()
                && onGround
                && !isFlightActive()
                && !flightController.isFlightOrGlideActive()
                && AutomatonBuiltInJobs.IDLE.equals(taskConfig.getJobId())
                && !getMovementController().hasActivePath()
                && !brain.getContext().getMiningController().isMining();
    }

    @Nullable
    @Override
    public IEntityLivingData onInitialSpawn(DifficultyInstance difficulty, @Nullable IEntityLivingData livingdata) {
        enablePersistence();
        dataManager.set(SLIM_MODEL, rand.nextBoolean());
        return super.onInitialSpawn(difficulty, livingdata);
    }

    @Override
    protected boolean canDespawn() {
        return false;
    }

    @Override
    public boolean isNoDespawnRequired() {
        return true;
    }

    @Override
    protected void despawnEntity() {
        this.idleTime = 0;
    }

    @Override
    public boolean canBeLeashedTo(EntityPlayer player) {
        return false;
    }

    @Nullable
    public UUID getOwnerUuid() {
        return dataManager.get(OWNER_UUID).orNull();
    }

    public void setOwnerUuid(@Nullable UUID ownerUuid) {
        dataManager.set(OWNER_UUID, Optional.fromNullable(ownerUuid));
        if (!readingNbt && addedToChunk && world != null && !world.isRemote) {
            com.x4yi.automata.world.AutomatonRegistryData registry =
                    com.x4yi.automata.world.AutomatonRegistryData.get(world);
            if (registry != null) {
                registry.recordActive(this);
            }
        }
    }

    public boolean isOwnedBy(EntityPlayer player) {
        UUID owner = getOwnerUuid();
        return owner != null && owner.equals(player.getUniqueID());
    }

    public boolean isDowned() {
        return dataManager.get(DOWNED);
    }

    public String getSkinName() {
        return dataManager.get(SKIN_NAME);
    }

    public void setSkinName(@Nullable String skinName) {
        if (skinName == null) {
            dataManager.set(SKIN_NAME, "");
            return;
        }
        String trimmed = skinName.trim();
        dataManager.set(SKIN_NAME, trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed);
    }

    public static String normalizeAutomatonName(@Nullable String rawName) {
        if (rawName == null) {
            return "";
        }
        String trimmed = rawName.trim();
        if (trimmed.startsWith(".")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.length() > 32) {
            return trimmed.substring(0, 32);
        }
        return trimmed;
    }

    public void setAutomatonName(@Nullable String rawName) {
        String normalized = normalizeAutomatonName(rawName);
        setCustomNameTag(normalized);
        setAlwaysRenderNameTag(!normalized.isEmpty());
        if (!readingNbt && addedToChunk && world != null && !world.isRemote) {
            com.x4yi.automata.world.AutomatonRegistryData registry =
                    com.x4yi.automata.world.AutomatonRegistryData.get(world);
            if (registry != null) {
                registry.recordActive(this);
            }
        }
    }

    public boolean isSlimModel() {
        return dataManager.get(SLIM_MODEL);
    }

    public void setSlimModel(boolean slim) {
        dataManager.set(SLIM_MODEL, slim);
    }

    public float getHunger() {
        return dataManager.get(HUNGER);
    }

    public void setHunger(float hunger) {
        dataManager.set(HUNGER, Math.max(0.0F, Math.min(MAX_HUNGER, hunger)));
    }

    public float getSaturation() {
        return dataManager.get(SATURATION);
    }

    public void setSaturation(float saturation) {
        dataManager.set(SATURATION, Math.max(0.0F, Math.min(getHunger(), saturation)));
    }

    private float foodExhaustionLevel;

    public void addExhaustion(float exhaustion) {
        if (exhaustion <= 0.0F || world == null || world.isRemote) {
            return;
        }
        foodExhaustionLevel = Math.min(foodExhaustionLevel + exhaustion, 40.0F);
        while (foodExhaustionLevel >= 4.0F) {
            foodExhaustionLevel -= 4.0F;
            float sat = getSaturation();
            if (sat > 0.0F) {
                setSaturation(sat - 1.0F);
            } else if (getHunger() > 0.0F) {
                setHunger(getHunger() - 1.0F);
            }
        }
    }

    public AutomatonInventory getInventory() {
        return inventory;
    }

    public AutomatonChunkLoader getChunkLoader() {
        return chunkLoader;
    }

    public HumanMovementController getMovementController() {
        return movementController;
    }

    public com.x4yi.automata.movement.FlightController getFlightController() {
        return flightController;
    }

    public boolean isFlightActive() {
        return dataManager.get(FLIGHT_ACTIVE);
    }

    public void setFlightActive(boolean flying) {
        if (dataManager.get(FLIGHT_ACTIVE) != flying) {
            dataManager.set(FLIGHT_ACTIVE, flying);
        }
    }

    public boolean isHoverFlightActive() {
        return dataManager.get(FLIGHT_HOVER);
    }

    public void setHoverFlightActive(boolean hover) {
        if (dataManager.get(FLIGHT_HOVER) != hover) {
            dataManager.set(FLIGHT_HOVER, hover);
        }
    }

    public ItemStack getEquippedFlightStack() {
        return dataManager.get(FLIGHT_ITEM);
    }

    public void setEquippedFlightStack(ItemStack stack) {
        ItemStack next = stack == null ? ItemStack.EMPTY : stack;
        ItemStack cur = dataManager.get(FLIGHT_ITEM);
        if (!ItemStack.areItemStacksEqual(cur, next)) {
            dataManager.set(FLIGHT_ITEM, next.isEmpty() ? ItemStack.EMPTY : next.copy());
        }
    }

    public long getLastOffhandThreatTick() {
        return lastOffhandThreatTick;
    }

    public void setLastOffhandThreatTick(long tick) {
        this.lastOffhandThreatTick = tick;
    }

    public void resetLastOffhandThreatTick() {
        this.lastOffhandThreatTick = Long.MIN_VALUE;
    }

    private int prevWingFlyTime;
    private int wingFlyTime;

    public float getWingFlyingAmount(float partialTicks) {
        float t = (prevWingFlyTime + (wingFlyTime - prevWingFlyTime) * partialTicks) / 20.0F;
        if (t <= 0.0F) {
            return 0.0F;
        }
        if (t >= 1.0F) {
            return 1.0F;
        }
        return t * t * (3.0F - 2.0F * t);
    }

    public AutomatonTaskConfig getTaskConfig() {
        return taskConfig;
    }

    public AutomatonBrain getBrain() {
        return brain;
    }

    public int getTicksSinceLastAttack() {
        return ticksSinceLastAttack;
    }

    public void resetAttackCooldown() {
        ticksSinceLastAttack = 0;
    }

    public boolean isAttackReady() {
        return ticksSinceLastAttack >= Math.ceil(getAttackCooldownPeriodTicks());
    }

    public double getAttackCooldownPeriodTicks() {
        double baseSpeed = 4.0D;
        ItemStack held = getHeldItemMainhand();
        if (!held.isEmpty()) {
            Collection<AttributeModifier> modifiers = held.getAttributeModifiers(EntityEquipmentSlot.MAINHAND)
                    .get(SharedMonsterAttributes.ATTACK_SPEED.getName());
            double additive = 0.0D;
            double multiplyBase = 0.0D;
            double multiplyTotal = 1.0D;
            for (AttributeModifier modifier : modifiers) {
                if (modifier.getOperation() == 0) {
                    additive += modifier.getAmount();
                } else if (modifier.getOperation() == 1) {
                    multiplyBase += modifier.getAmount();
                } else if (modifier.getOperation() == 2) {
                    multiplyTotal *= 1.0D + modifier.getAmount();
                }
            }
            baseSpeed = (baseSpeed + additive) * (1.0D + multiplyBase) * multiplyTotal;
        }
        return computeAttackCooldownTicks(baseSpeed);
    }

    public static double computeAttackCooldownTicks(double attackSpeed) {
        double clamped = Math.max(0.1D, attackSpeed);
        return 20.0D / clamped;
    }

    public static int computeEatDurationTicks(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        return AutomatonEatingController.computeEatDurationTicks(stack);
    }

    public boolean isEating() {
        return eatingController.isEating();
    }

    public void markThrownProjectileActive(long untilTick) {
        if (untilTick > this.activeThrownProjectileUntilTick) {
            this.activeThrownProjectileUntilTick = untilTick;
        }
    }

    public boolean hasActiveThrownProjectile(long nowTick) {
        return nowTick < this.activeThrownProjectileUntilTick;
    }

    public float getHealthRatio() {
        return getHealth() / Math.max(1.0F, getMaxHealth());
    }

    @Override
    protected void onItemUseFinish() {
        if (eatingController.isEating()) {
            return;
        }
        super.onItemUseFinish();
    }

    public static int countActiveBotsForPlayer(World world, UUID playerUuid) {
        int count = 0;
        for (EntityAutomaton bot : world.getEntities(EntityAutomaton.class, e -> !e.isDead)) {
            if (playerUuid.equals(bot.getOwnerUuid())) {
                count++;
            }
        }
        return count;
    }

    @Override
    protected void updateAITasks() {
        super.updateAITasks();
        if (!world.isRemote && !isDowned()) {
            brain.tickServer();
            flightController.tickServer(this);
            updateSwimming();
            com.x4yi.automata.movement.SwimController.tickIdleSurfaceBreathing(this);
        }
    }

    @Override
    public void onLivingUpdate() {
        long benchStart = (!world.isRemote && com.x4yi.automata.bench.InGameBenchmarkProfiler.isActive())
                ? System.nanoTime()
                : 0L;
        try {
            updateArmSwingProgress();
        prevSwimAnimation = swimAnimation;
        prevWingFlyTime = wingFlyTime;
        boolean visuallyFlying = isFlightActive() && !isRiding();
        wingFlyTime = visuallyFlying ? Math.min(20, wingFlyTime + 1) : Math.max(0, wingFlyTime - 1);
        if (isDowned()) {
            motionX = 0.0D;
            motionZ = 0.0D;
            setSprinting(false);
            setSwimming(false);
            swimAnimation = 0.0F;
            prevSwimAnimation = 0.0F;
            getNavigator().clearPath();
            setAttackTarget(null);
            updatePoseHitbox(true);
        } else if (isRiding()) {
            swimAnimation = 0.0F;
            prevSwimAnimation = 0.0F;
            if (world.isRemote) {
                updatePoseHitbox(false);
            }
        } else {
            if (world.isRemote) {
                updatePoseHitbox(false);
            }
            swimAnimation = stepSwimAnimation(swimAnimation, isSwimming());
        }
        super.onLivingUpdate();

        if (!world.isRemote) {
            if (!addedToChunk && !isDead) {
                com.x4yi.automata.world.AutomatonLifecycleGuard.ensureAddedToChunk(this);
            }
            if (ticksExisted % 20 == 0) {
                com.x4yi.automata.world.AutomatonRegistryData registry =
                        com.x4yi.automata.world.AutomatonRegistryData.get(world);
                if (registry != null) {
                    registry.recordActive(this);
                }
            }
            if (ticksSinceLastAttack < 200) {
                ticksSinceLastAttack++;
            }
            if (isDowned()
                    || ticksExisted % 20 == 0
                    || (com.x4yi.automata.compat.SrpCompat.isSrpLoaded()
                            && AutomataConfig.cothImmune
                            && getEntityData().hasKey(com.x4yi.automata.compat.SrpCompat.SRP_COTH_IMMUNITY_TAG))) {
                com.x4yi.automata.compat.SrpCompat.enforceTickImmunity(this);
            }
            if (!isDowned()) {
                if (isEntityAlive()
                        && BudgetedTickScheduler.shouldRun(
                                world.getTotalWorldTime(),
                                getEntityId(),
                                4,
                                world.getMinecraftServer())) {
                    pickupNearbyItems();
                }
                if (world instanceof WorldServer worldServer) {
                    com.x4yi.automata.compat.ModCompatBridge.tickEntityCompat(this, worldServer);
                }
                if (ticksExisted % 40 == 0) {
                    inventory.tryFlushOverflowToMain();
                }
                tickHungerAndHealing();
                if (getOwnerUuid() != null) {
                    chunkLoader.update();
                }
            } else {
                cancelEating();
                brain.getContext().stopNavigation();
                brain.getContext().resetMining();
                if (ticksExisted <= 2 || ticksExisted % 20 == 0) {
                    flightController.syncEquippedFlightStack(this);
                }
                if (ticksExisted % 5 == 0) {
                    clearHostileAggroOnSelf();
                }
                if (getOwnerUuid() != null) {
                    brain.getContext().getBlackboard().reportDowned(getEntityId(), getPosition(), world.getTotalWorldTime());
                }
                chunkLoader.releaseAll();
            }
        }
        } finally {
            if (benchStart != 0L) {
                com.x4yi.automata.bench.InGameBenchmarkProfiler.record(
                        com.x4yi.automata.bench.InGameBenchmarkProfiler.Phase.LIVING_UPDATE,
                        System.nanoTime() - benchStart);
            }
        }
    }

    public boolean isAlliedWith(@Nullable EntityAutomaton other) {
        if (other == null || other == this) {
            return false;
        }
        UUID myOwner = getOwnerUuid();
        UUID otherOwner = other.getOwnerUuid();
        if (myOwner != null && myOwner.equals(otherOwner)) {
            return true;
        }
        if (myOwner == null && otherOwner == null) {
            String myChannel = taskConfig.getSquadChannel();
            String otherChannel = other.taskConfig.getSquadChannel();
            return myChannel != null && !myChannel.isEmpty() && myChannel.equals(otherChannel);
        }
        return false;
    }

    public boolean isInSameSquadWith(@Nullable EntityAutomaton other) {
        if (!isAlliedWith(other)) {
            return false;
        }
        String myChannel = taskConfig.getSquadChannel();
        String otherChannel = other.taskConfig.getSquadChannel();
        String normMine = myChannel == null ? "" : myChannel.trim();
        String normOther = otherChannel == null ? "" : otherChannel.trim();
        return normMine.equals(normOther);
    }

    @Override
    protected void collideWithEntity(net.minecraft.entity.Entity entityIn) {
        if (entityIn instanceof EntityAutomaton other
                && isEntityAlive()
                && other.isEntityAlive()
                && !isDowned()
                && !other.isDowned()
                && (isAlliedWith(other) || isEitherInActiveParkour(other) || isEitherClaimingBuildSpace(other))) {
            return;
        }
        super.collideWithEntity(entityIn);
    }

    @Override
    public void applyEntityCollision(net.minecraft.entity.Entity entityIn) {
        if (entityIn instanceof EntityAutomaton other
                && isEntityAlive()
                && other.isEntityAlive()
                && !isDowned()
                && !other.isDowned()
                && (isAlliedWith(other) || isEitherInActiveParkour(other) || isEitherClaimingBuildSpace(other))) {
            return;
        }
        super.applyEntityCollision(entityIn);
    }

    private boolean isEitherClaimingBuildSpace(EntityAutomaton other) {
        if (world == null || world.isRemote) {
            return false;
        }
        long now = world.getTotalWorldTime();
        return com.x4yi.automata.movement.construction.BuildYieldService.isBuilderClaiming(this, now)
                || com.x4yi.automata.movement.construction.BuildYieldService.isBuilderClaiming(other, now);
    }

    private boolean isEitherInActiveParkour(EntityAutomaton other) {
        if (world == null || world.isRemote) {
            return false;
        }
        int dim = world.provider.getDimension();
        long now = world.getTotalWorldTime();
        return com.x4yi.automata.coordination.ParkourSlotCoordinator.isBotInActiveParkour(dim, getEntityId(), now)
                || com.x4yi.automata.coordination.ParkourSlotCoordinator.isBotInActiveParkour(dim, other.getEntityId(), now);
    }

    private void tickHungerAndHealing() {
        hungerTickCounter++;

        int drainInterval = isSprinting() ? 40 : 200;
        if (hungerTickCounter % drainInterval == 0) {
            float sat = getSaturation();
            if (sat > 0.0F) {
                setSaturation(sat - 0.5F);
            } else if (getHunger() > 0.0F) {
                setHunger(getHunger() - 0.5F);
            }
        }

        if (getHunger() <= 6.0F && isSprinting()) {
            setSprinting(false);
        }

        if (isEating() && world instanceof WorldServer worldServer) {
            tickActiveEating(worldServer);
        } else {
            boolean shouldEat = getHunger() <= 14.0F || (getHealth() < getMaxHealth() && getHunger() < 18.0F);
            if (shouldEat && hungerTickCounter % 20 == 0 && world instanceof WorldServer) {
                ItemStack consumed = inventory.consumeOneFood();
                if (!consumed.isEmpty()) {
                    startEating(consumed);
                }
            }
        }

        if (getHealth() < getMaxHealth()) {
            boolean fastSaturationHeal = getHunger() >= MAX_HUNGER && getSaturation() > 0.0F;
            int healInterval = fastSaturationHeal ? 10 : 80;
            if ((fastSaturationHeal || getHunger() >= 18.0F) && hungerTickCounter % healInterval == 0) {
                heal(1.0F);
                if (getSaturation() > 0.0F) {
                    setSaturation(getSaturation() - 1.0F);
                } else {
                    setHunger(getHunger() - 1.0F);
                }
            }
        }
    }

    private void startEating(ItemStack foodStack) {
        eatingController.startEating(this, foodStack);
    }

    private void tickActiveEating(WorldServer worldServer) {
        eatingController.tick(this, worldServer);
    }

    public void cancelEating() {
        eatingController.cancel(this);
    }

    @Override
    protected boolean processInteract(EntityPlayer player, EnumHand hand) {
        if (hand != EnumHand.MAIN_HAND) {
            return false;
        }
        ItemStack held = player.getHeldItem(hand);
        if (held.getItem() instanceof ItemAutomaStaff) {
            return false;
        }
        if (world.isRemote) {
            return true;
        }

        if (isDowned()) {
            if (held.getItem() instanceof ItemFood food) {
                int healAmount = food.getHealAmount(held);
                if (!player.capabilities.isCreativeMode) {
                    held.shrink(1);
                }
                setHunger(getHunger() + healAmount);
                revive(0.5F);
                return true;
            }
            if (held.isEmpty()) {
                revive(0.3F);
                return true;
            }
            return false;
        }

        if (getOwnerUuid() == null && held.getItem() instanceof ItemFood food) {
            int limit = AutomataConfig.maxBotsPerPlayer;
            if (limit > 0 && countActiveBotsForPlayer(world, player.getUniqueID()) >= limit) {
                player.sendStatusMessage(new TextComponentTranslation("message.automata.limit_reached", limit), true);
                return false;
            }
            int healAmount = food.getHealAmount(held);
            if (!player.capabilities.isCreativeMode) {
                held.shrink(1);
            }
            setOwnerUuid(player.getUniqueID());
            setHunger(getHunger() + healAmount);
            heal(healAmount);
            world.setEntityState(this, (byte) 7);
            return true;
        }

        if ((isOwnedBy(player) || player.canUseCommand(2, "")) && player instanceof EntityPlayerMP) {
            if (getOwnerUuid() == null) {
                setOwnerUuid(player.getUniqueID());
            }
            player.openGui(AutomataMod.instance, AutomatonGuiHandler.GUI_AUTOMATON, world, getEntityId(), 0, 0);
            return true;
        }

        return super.processInteract(player, hand);
    }

    @Override
    public void handleStatusUpdate(byte id) {
        if (id == 7) {
            for (int i = 0; i < 7; i++) {
                double dx = rand.nextGaussian() * 0.02D;
                double dy = rand.nextGaussian() * 0.02D;
                double dz = rand.nextGaussian() * 0.02D;
                world.spawnParticle(
                        EnumParticleTypes.HEART,
                        posX + rand.nextFloat() * width * 2.0F - width,
                        posY + 0.5D + rand.nextFloat() * height,
                        posZ + rand.nextFloat() * width * 2.0F - width,
                        dx, dy, dz);
            }
            return;
        }
        super.handleStatusUpdate(id);
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        if (forceTerminating) {
            return super.attackEntityFrom(source, amount);
        }
        if (source == DamageSource.OUT_OF_WORLD && (amount >= Float.MAX_VALUE || posY < -64.0D)) {
            if (!world.isRemote) {
                forceTerminate(source);
            }
            return true;
        }
        if (source.getTrueSource() instanceof net.minecraftforge.common.util.FakePlayer fake
                && FakePlayerService.isAutomataFakePlayer(fake)) {
            return false;
        }
        if (isDowned() || (!forceTerminating && ticksExisted < reviveGraceUntilTick)) {
            return false;
        }
        amount = com.x4yi.automata.world.AutomatonLifecycleGuard.sanitizeDamageAmount(
                amount, getHealth(), getMaxHealth(), source, forceTerminating);
        if (amount <= 0.0F) {
            return false;
        }
        if (!world.isRemote
                && world instanceof WorldServer ws
                && com.x4yi.automata.compat.SrpCompat.isSrpLoaded()
                && com.x4yi.automata.compat.SrpCompat.hasAnyAdaptiveArmor(this)) {
            amount = FakePlayerService.processSrpArmorAdaptation(ws, this, source, amount);
            if (amount <= 0.0F) {
                return false;
            }
        }
        if (!world.isRemote && world instanceof WorldServer ws) {
            amount = com.x4yi.automata.compat.BaublesCompat.forwardHurtToBaubles(ws, this, source, amount);
            if (amount <= 0.0F) {
                return false;
            }
        }
        return super.attackEntityFrom(source, amount);
    }

    @Override
    public boolean attackable() {
        return !isDowned() && super.attackable();
    }

    @Override
    public boolean canBeAttackedWithItem() {
        return !isDowned() && super.canBeAttackedWithItem();
    }

    public void enterDownedState() {
        dataManager.set(DOWNED, true);
        deathTime = 0;
        dead = false;
        updatePoseHitbox(true);
        clearNeededTool();
        setHealth(1.0F);
        extinguish();
        setSprinting(false);
        setSwimming(false);
        flightController.resetAll();
        setFlightActive(false);
        setHoverFlightActive(false);
        wingFlyTime = 0;
        prevWingFlyTime = 0;
        getNavigator().clearPath();
        setAttackTarget(null);
        setRevengeTarget(null);
        chunkLoader.releaseAll();
        if (!world.isRemote) {
            brain.getContext().getBlackboard().purgeBot(getEntityId());
            com.x4yi.automata.world.AutomatonRegistryData registry =
                    com.x4yi.automata.world.AutomatonRegistryData.get(world);
            if (registry != null) {
                registry.recordActive(this);
            }
        }
        com.x4yi.automata.compat.SrpCompat.enforceTickImmunity(this);
        clearHostileAggroOnSelf();
    }

    private void clearHostileAggroOnSelf() {
        AutomatonItemPickup.clearHostileAggroOnSelf(this);
    }

    public void revive(float healthFraction) {
        if (!isDowned()) {
            return;
        }
        dataManager.set(DOWNED, false);
        deathTime = 0;
        dead = false;
        if (!world.isRemote
                && com.x4yi.automata.compat.AquaAcrobaticsCompat.isLoaded()
                && !canStandUpFromSwim()) {
            setSwimming(true);
        }
        updatePoseHitbox(false);
        float targetHealth = Math.max(2.0F, getMaxHealth() * Math.max(0.1F, Math.min(1.0F, healthFraction)));
        setHealth(targetHealth);
        reviveGraceUntilTick = ticksExisted + 40;
        hurtResistantTime = 40;
        if (!world.isRemote) {
            brain.getContext().getBlackboard().clearDowned(getEntityId());
            com.x4yi.automata.world.AutomatonRegistryData registry =
                    com.x4yi.automata.world.AutomatonRegistryData.get(world);
            if (registry != null) {
                registry.recordActive(this);
            }
        }
    }

    public void forceTerminate(DamageSource source) {
        forceTerminating = true;
        terminated = true;
        try {
            dataManager.set(DOWNED, false);
            attackEntityFrom(source, Float.MAX_VALUE);
            if (!isDead) {
                setHealth(0.0F);
                onDeath(source);
            }
        } finally {
            forceTerminating = false;
        }
    }

    @Override
    protected void onDeathUpdate() {
        if (!forceTerminating && !terminated) {
            deathTime = 0;
            dead = false;
            if (!world.isRemote) {
                enterDownedState();
            }
            return;
        }
        super.onDeathUpdate();
    }

    @Override
    public void onDeath(DamageSource cause) {
        if (!forceTerminating && !terminated) {
            if (!world.isRemote) {
                enterDownedState();
            }
            return;
        }
        if (!world.isRemote) {
            chunkLoader.releaseAll();
            dropInventoryContents();
        }
        super.onDeath(cause);
    }

    @Override
    public boolean isPotionApplicable(net.minecraft.potion.PotionEffect potioneffectIn) {
        if (potioneffectIn != null
                && AutomataConfig.cothImmune
                && com.x4yi.automata.compat.SrpCompat.isSrpLoaded()
                && com.x4yi.automata.compat.SrpCompat.isCothPotion(potioneffectIn.getPotion())) {
            return false;
        }
        return super.isPotionApplicable(potioneffectIn);
    }

    private void dropInventoryContents() {
        if (inventoryDropped) {
            return;
        }
        inventoryDropped = true;
        AutomatonItemPickup.dropAllInventoryContents(this);
    }

    @Override
    @Nullable
    public net.minecraft.entity.Entity changeDimension(
            int dimensionIn,
            net.minecraftforge.common.util.ITeleporter teleporter) {
        if (world == null || world.isRemote) {
            return super.changeDimension(dimensionIn, teleporter);
        }
        changingDimension = true;
        try {
            cancelEating();
            cleanupServerState();
            return super.changeDimension(dimensionIn, teleporter);
        } finally {
            changingDimension = false;
        }
    }

    @Override
    public void setDead() {
        if (world != null && !world.isRemote && !isDead) {
            com.x4yi.automata.world.AutomatonLifecycleGuard.RemovalReason reason =
                    com.x4yi.automata.world.AutomatonLifecycleGuard.classifyServerSetDead(
                            this, forceTerminating || terminated, changingDimension);
            if (!com.x4yi.automata.world.AutomatonLifecycleGuard.handleServerSetDead(this, reason)) {
                return;
            }
            if ((reason == com.x4yi.automata.world.AutomatonLifecycleGuard.RemovalReason.SRP_CONVERSION
                            || reason == com.x4yi.automata.world.AutomatonLifecycleGuard.RemovalReason.EXTERNAL_UNAUTHORIZED)
                    && !inventoryDropped) {
                dropInventoryContents();
            }
        }
        cleanupServerState();
        super.setDead();
    }

    @Override
    public void onRemovedFromWorld() {
        if (world != null && !world.isRemote) {
            if (!isDead && !changingDimension) {
                com.x4yi.automata.world.AutomatonRegistryData registry =
                        com.x4yi.automata.world.AutomatonRegistryData.get(world);
                if (registry != null) {
                    registry.recordUnloaded(this);
                }
            }
            com.x4yi.automata.world.AutomatonLifecycleGuard.onBotRemovedFromWorld(this);
        }
        cleanupServerState();
        super.onRemovedFromWorld();
    }

    private void cleanupServerState() {
        resetLastOffhandThreatTick();
        flightController.resetAll();
        setFlightActive(false);
        setHoverFlightActive(false);
        com.x4yi.automata.compat.flight.FlightProviderRegistry.onEntityRemoved(this);
        if (world != null && !world.isRemote) {
            brain.getContext().cancelPendingPath();
            brain.getContext().resetMining();
            com.x4yi.automata.coordination.SquadBlackboard cachedBoard = brain.getContext().getCachedBlackboard();
            if (cachedBoard != null) {
                cachedBoard.purgeBot(getEntityId());
            }
            com.x4yi.automata.coordination.ParkourSlotCoordinator.release(
                    world.provider.getDimension(), getEntityId());
            com.x4yi.automata.compat.SpartanWeaponryCompat.onEntityRemoved(this);
            chunkLoader.releaseAll();
        }
    }

    @Override
    public boolean hasCapability(Capability<?> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return true;
        }
        return super.hasCapability(capability, facing);
    }

    @Nullable
    @Override
    public <T> T getCapability(Capability<T> capability, @Nullable EnumFacing facing) {
        if (capability == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(inventory.getCapabilityInventory());
        }
        return super.getCapability(capability, facing);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound compound) {
        super.writeEntityToNBT(compound);
        UUID owner = getOwnerUuid();
        if (owner != null) {
            compound.setUniqueId("OwnerUUID", owner);
        }
        compound.setBoolean("Downed", isDowned());
        compound.setString("SkinName", getSkinName());
        compound.setBoolean("SlimModel", isSlimModel());
        compound.setFloat("Hunger", getHunger());
        compound.setFloat("Saturation", getSaturation());
        compound.setTag("AutomatonInv", inventory.serializeNBT());
        compound.setTag("TaskConfig", taskConfig.serializeNBT());
        flightController.writeToNBT(compound);
        eatingController.writeToNBT(compound);
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound compound) {
        readingNbt = true;
        try {
            super.readEntityFromNBT(compound);
            enablePersistence();
            if (compound.hasUniqueId("OwnerUUID")) {
                setOwnerUuid(compound.getUniqueId("OwnerUUID"));
            } else {
                setOwnerUuid(null);
            }
            dataManager.set(DOWNED, compound.getBoolean("Downed"));
            updatePoseHitbox(isDowned());
            setSkinName(compound.getString("SkinName"));
            if (compound.hasKey("SlimModel")) {
                setSlimModel(compound.getBoolean("SlimModel"));
            }
            if (compound.hasKey("Hunger")) {
                setHunger(compound.getFloat("Hunger"));
            }
            if (compound.hasKey("Saturation")) {
                setSaturation(compound.getFloat("Saturation"));
            }
            if (compound.hasKey("AutomatonInv")) {
                inventory.deserializeNBT(compound.getCompoundTag("AutomatonInv"));
            }
            if (compound.hasKey("TaskConfig")) {
                taskConfig.deserializeNBT(compound.getCompoundTag("TaskConfig"));
            }
            flightController.readFromNBT(compound);
            eatingController.readFromNBT(compound);
            getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.10D);
        } finally {
            readingNbt = false;
        }
    }

    @Override
    public void travel(float strafe, float vertical, float forward) {
        if (!isDowned() && !isRiding() && isInWater() && isSwimming() && isServerWorld()) {
            double prevY = posY;
            float drag = isSprinting() ? 0.9F : getWaterSlowDown();
            float accel = 0.02F;
            float depthStrider = Math.min(3.0F, EnchantmentHelper.getDepthStriderModifier(this));
            if (!onGround) {
                depthStrider *= 0.5F;
            }
            if (depthStrider > 0.0F) {
                drag += (0.54600006F - drag) * depthStrider / 3.0F;
                accel += (getAIMoveSpeed() - accel) * depthStrider / 3.0F;
            }
            moveRelative(strafe, vertical, forward, accel);

            if (forward > 0.1F) {
                double lookY = getLookVec().y;
                double factor = lookY < -0.2D ? 0.085D : 0.06D;
                BlockPos headProbe = new BlockPos(posX, posY + 0.9D, posZ);
                boolean waterAboveHead = world.isBlockLoaded(headProbe)
                        && com.x4yi.automata.compat.AquaAcrobaticsCompat.isSwimmableWater(world.getBlockState(headProbe));
                if (com.x4yi.automata.movement.AquaticMotionPolicy.shouldAllowVerticalLookThrust(
                        lookY, isJumping, surfacingForAir, waterAboveHead)) {
                    motionY += (lookY - motionY) * factor;
                } else if (motionY > 0.0D) {
                    motionY *= 0.45D;
                }
            }

            move(MoverType.SELF, motionX, motionY, motionZ);
            motionX *= drag;
            motionY *= 0.8D;
            motionZ *= drag;
            motionY = com.x4yi.automata.movement.AquaticMotionPolicy.applyAquaWaterGravity(
                    motionY, isSprinting(), hasNoGravity());

            if (collidedHorizontally
                    && isOffsetPositionInLiquid(motionX, motionY + 0.6000000238418579D - posY + prevY, motionZ)) {
                motionY = 0.30D;
            }

            prevLimbSwingAmount = limbSwingAmount;
            double dx = posX - prevPosX;
            double dz = posZ - prevPosZ;
            float swing = MathHelper.sqrt(dx * dx + dz * dz) * 4.0F;
            if (swing > 1.0F) {
                swing = 1.0F;
            }
            limbSwingAmount += (swing - limbSwingAmount) * 0.4F;
            limbSwing += limbSwingAmount;
            return;
        }
        super.travel(strafe, vertical, forward);
    }

    @Override
    protected void updateEquipmentIfNeeded(EntityItem itemEntity) {
        tryPickupItem(itemEntity);
    }

    private void pickupNearbyItems() {
        AutomatonItemPickup.pickupNearbyItems(this);
    }

    public boolean tryPickupItem(EntityItem itemEntity) {
        return AutomatonItemPickup.tryPickupItem(this, itemEntity);
    }
}

