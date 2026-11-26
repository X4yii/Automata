package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLilyPad;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.MobEffects;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.compat.AquaAcrobaticsCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

public final class SwimController {

    private static final int AIR_BFS_MAX_VISITED = 512;
    private static final long AIR_ESCAPE_CACHE_TICKS = 15L;
    private static final int WATER_SCAFFOLD_STUCK_TICKS = 10;
    private static final int[][] BFS_DIRS = {
        {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}
    };

    private SwimController() {}

    public static boolean isDryShoreStep(World world, int stepX, int stepY, int stepZ) {
        BlockPos stepPos = new BlockPos(stepX, stepY, stepZ);
        if (!world.isBlockLoaded(stepPos)) {
            return false;
        }
        IBlockState atStep = world.getBlockState(stepPos);
        if (AquaAcrobaticsCompat.isSwimmableWater(atStep) || atStep.getMaterial() == Material.LAVA) {
            return false;
        }
        Block stepBlock = atStep.getBlock();
        if (stepBlock instanceof BlockLilyPad
                || (stepBlock instanceof BlockSlab slab && !slab.isDouble())) {
            BlockPos above = stepPos.up();
            return world.isBlockLoaded(above) && CellClassifier.isPassable(world, above);
        }
        if (!CellClassifier.isPassable(world, stepPos)) {
            return false;
        }
        BlockPos below = stepPos.down();
        if (!world.isBlockLoaded(below)) {
            return false;
        }
        IBlockState belowState = world.getBlockState(below);
        if (AquaAcrobaticsCompat.isSwimmableWater(belowState) || belowState.getMaterial() == Material.LAVA) {
            return false;
        }
        return CellClassifier.isSolidSupport(world, below);
    }

    public static boolean updateAirHysteresis(EntityAutomaton bot, boolean miningActive) {
        if (bot == null || bot.world == null) {
            return false;
        }
        boolean inWater = bot.isInWater();
        boolean hasWaterBreathing = bot.isPotionActive(MobEffects.WATER_BREATHING) || bot.canBreatheUnderwater();
        if (!inWater || hasWaterBreathing) {
            bot.setSurfacingForAir(false);
            return false;
        }
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        int resp = EnchantmentHelper.getRespirationModifier(bot);
        boolean surfacing = AquaticMotionPolicy.updateAirSurfaceHysteresis(
                bot.isSurfacingForAir(),
                bot.getAir(),
                true,
                false,
                col.inBubbleColumn(),
                miningActive,
                AquaAcrobaticsCompat.isSlowAirReplenishEnabled(),
                resp,
                bot.getMaxObservedAir());
        bot.setSurfacingForAir(surfacing);
        return surfacing;
    }

    public static boolean needsAirSurface(EntityAutomaton bot, boolean miningActive) {
        return updateAirHysteresis(bot, miningActive);
    }

    public static boolean isAirEmergency(EntityAutomaton bot) {
        if (bot == null || bot.world == null || !bot.isInWater()
                || bot.isPotionActive(MobEffects.WATER_BREATHING)
                || bot.canBreatheUnderwater()) {
            return false;
        }
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        return AquaticMotionPolicy.isAirEmergency(
                bot.getAir(),
                true,
                false,
                col.inBubbleColumn(),
                col.hasCeilingAbove());
    }

    public static boolean shouldUseVanillaFloatAI(EntityAutomaton bot) {
        if (bot == null || bot.world == null || bot.isDowned() || !bot.isInWater()) {
            return false;
        }
        if (bot.isSurfacingForAir()) {
            return false;
        }
        HumanMovementController move = bot.getMovementController();
        if (move != null && (move.hasActivePath() || move.isDirectControlActive())) {
            return false;
        }
        if (AquaAcrobaticsCompat.isLoaded() && (bot.isSwimming() || bot.hasUnderwaterObjective())) {
            return false;
        }
        if (bot.getBrain() != null && bot.getBrain().getContext().getMiningController().isMining()) {
            return false;
        }
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        if (col.depth() < AquaticMotionPolicy.MIN_SWIM_ENTER_DEPTH && bot.onGround) {
            return false;
        }
        return !bot.hasUnderwaterObjective();
    }

    public static void tickIdleSurfaceBreathing(EntityAutomaton bot) {
        if (bot == null || bot.world == null || bot.world.isRemote || bot.isDowned() || !bot.isInWater()) {
            return;
        }
        if (!bot.isSurfacingForAir()) {
            return;
        }
        HumanMovementController move = bot.getMovementController();
        if (move != null && (move.hasActivePath() || move.isDirectControlActive())) {
            return;
        }
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        if (!col.hasCeilingAbove()) {
            applyCalmSurfaceBreathing(bot, col);
        }
    }

    public static boolean isDeepWaterForCombat(EntityAutomaton bot, @Nullable EntityLivingBase target) {
        if (bot == null || bot.world == null || !bot.isInWater()) {
            return false;
        }
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        boolean inCombat = bot.isInActiveAquaticCombat();
        double minDepth = inCombat ? AquaticMotionPolicy.MIN_SWIM_KEEP_DEPTH : AquaticMotionPolicy.MIN_SWIM_ENTER_DEPTH;
        if (bot.isSwimming() || bot.isInsideOfMaterial(Material.WATER) || col.depth() >= minDepth) {
            return true;
        }
        return target != null
                && target.isInWater()
                && target.isInsideOfMaterial(Material.WATER)
                && col.depth() >= AquaticMotionPolicy.MIN_SWIM_KEEP_DEPTH;
    }

    public static boolean isSubmergedForRanged(EntityAutomaton bot) {
        if (bot == null || bot.world == null || !bot.isInWater()) {
            return false;
        }
        if (bot.isSwimming() || bot.isInsideOfMaterial(Material.WATER)) {
            return true;
        }
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();
        return col.depth() >= AquaticMotionPolicy.MIN_SWIM_ENTER_DEPTH && !bot.onGround;
    }

    public static void applyCalmSurfaceBreathing(
            EntityAutomaton bot,
            AquaticMotionPolicy.WaterColumnInfo col) {
        boolean eyesInWater = bot.isInsideOfMaterial(Material.WATER);
        bot.motionY = AquaticMotionPolicy.computeSurfaceBreathingMotionY(
                eyesInWater, bot.motionY, bot.posY, col.surfaceY(), bot.getEyeHeight());
        if (eyesInWater && !col.hasCeilingAbove()) {
            bot.getJumpHelper().setJumping();
        }
    }

    @Nullable
    public static BlockPos findNearestAirOrBubbleSpot(EntityAutomaton bot, int radiusXZ, int radiusY) {
        if (bot == null || bot.world == null) {
            return null;
        }
        long now = bot.world.getTotalWorldTime();
        BlockPos cached = bot.getCachedAirEscapeSpot(now, AIR_ESCAPE_CACHE_TICKS);
        if (cached != null) {
            return cached;
        }
        BlockPos found = findReachableAirOrBubbleBfs(bot.world, bot.getPosition(), radiusXZ, radiusY);
        bot.cacheAirEscapeSpot(found, now);
        return found;
    }

    @Nullable
    private static BlockPos findReachableAirOrBubbleBfs(World world, BlockPos origin, int radiusXZ, int radiusY) {
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(128);
        LongOpenHashSet visited = new LongOpenHashSet(256);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        long startKey = PackedPos.pack(ox, oy, oz);
        queue.enqueue(startKey);
        visited.add(startKey);
        int expanded = 0;

        while (!queue.isEmpty() && expanded < AIR_BFS_MAX_VISITED) {
            long packed = queue.dequeueLong();
            expanded++;
            int cx = PackedPos.unpackX(packed);
            int cy = PackedPos.unpackY(packed);
            int cz = PackedPos.unpackZ(packed);

            for (int[] dir : BFS_DIRS) {
                int nx = cx + dir[0];
                int ny = cy + dir[1];
                int nz = cz + dir[2];
                if (ny < 1 || ny > 254
                        || Math.abs(nx - ox) > radiusXZ
                        || Math.abs(nz - oz) > radiusXZ
                        || ny < oy - 2
                        || ny > oy + radiusY) {
                    continue;
                }
                long nKey = PackedPos.pack(nx, ny, nz);
                if (!visited.add(nKey)) {
                    continue;
                }
                cursor.setPos(nx, ny, nz);
                if (!world.isBlockLoaded(cursor)) {
                    continue;
                }
                IBlockState state = world.getBlockState(cursor);
                if (AquaAcrobaticsCompat.isUpwardBubbleColumn(state)) {
                    return new BlockPos(nx, ny, nz);
                }
                if (state.getMaterial() == Material.AIR) {
                    cursor.setPos(nx, Math.min(254, ny + 1), nz);
                    if (!world.getBlockState(cursor).getMaterial().blocksMovement()) {
                        return new BlockPos(nx, ny, nz);
                    }
                    continue;
                }
                if (AquaAcrobaticsCompat.isSwimmableWater(state) || !state.getMaterial().blocksMovement()) {
                    if (state.getMaterial() != Material.LAVA && state.getMaterial() != Material.FIRE) {
                        queue.enqueue(nKey);
                    }
                }
            }
        }
        return null;
    }

    public static void tickWaterNavigation(
            EntityAutomaton bot,
            HumanMovementController movement,
            MotorController motorController,
            BlockPlacementService placementService,
            int stepX,
            int stepY,
            int stepZ,
            double steerX,
            double steerZ,
            double targetY,
            boolean miningActive,
            boolean canSprint,
            int stuckTicks,
            @Nullable com.x4yi.automata.ai.AutomatonAIContext aiCtx) {
        boolean needsAirInWater = updateAirHysteresis(bot, miningActive);
        AquaticMotionPolicy.WaterColumnInfo col = bot.getCachedWaterColumn();

        if (needsAirInWater) {
            if (col.hasCeilingAbove()) {
                if (canSprint) {
                    bot.setSprinting(true);
                }
                BlockPos airSpot = findNearestAirOrBubbleSpot(bot, 12, 6);
                double destX = airSpot != null ? airSpot.getX() + 0.5D : steerX;
                double destZ = airSpot != null ? airSpot.getZ() + 0.5D : steerZ;
                double escapeY = AquaticMotionPolicy.computeSubmergedCruiseY(
                        airSpot != null ? airSpot.getY() : bot.posY, col.floorY(), col.surfaceY(), col.depth(), false);
                CameraController.lookSmoothlyAt(bot, destX, escapeY + 0.25D, destZ, MovementPace.FAST);
                motorController.applyDirectionalMovement(bot, destX, destZ, aiCtx);
                if (bot.posY > col.surfaceY() - 0.70D && bot.motionY > -0.04D) {
                    bot.motionY = Math.min(bot.motionY, -0.04D);
                }
                return;
            }
            CameraController.lookSmoothlyAt(bot, steerX, col.surfaceY() + 0.4D, steerZ, MovementPace.FAST);
            motorController.applyDirectionalMovement(bot, steerX, steerZ, aiCtx);
            applyCalmSurfaceBreathing(bot, col);
            return;
        }

        boolean stepIsDry = isDryShoreStep(bot.world, stepX, stepY, stepZ);

        if (!bot.isSwimming() && col.depth() < AquaticMotionPolicy.MIN_SWIM_ENTER_DEPTH && bot.onGround) {
            CameraController.lookSmoothlyAt(bot, steerX, targetY + bot.getEyeHeight(), steerZ, MovementPace.NORMAL);
            motorController.applyDirectionalMovement(bot, steerX, steerZ, aiCtx);
            if (!miningActive && ((stepIsDry && targetY > bot.posY + 0.15D) || bot.collidedHorizontally)) {
                bot.getJumpHelper().setJumping();
            }
            return;
        }

        if (!miningActive && canSprint) {
            bot.setSprinting(true);
        }

        boolean exitingToDryShore = !miningActive && stepIsDry && targetY >= col.surfaceY() - 0.35D;
        double cruiseY = AquaticMotionPolicy.computeSubmergedCruiseY(
                targetY, col.floorY(), col.surfaceY(), col.depth(), exitingToDryShore);
        double lookY = exitingToDryShore ? (targetY + bot.getEyeHeight()) : (cruiseY + 0.25D);
        CameraController.lookSmoothlyAt(bot, steerX, lookY, steerZ, MovementPace.FAST);
        motorController.applyDirectionalMovement(bot, steerX, steerZ, aiCtx);

        boolean climbingOut = exitingToDryShore
                || (!miningActive && bot.collidedHorizontally && stepIsDry && targetY >= bot.posY - 0.15D);
        if (climbingOut) {
            bot.getJumpHelper().setJumping();
            if (bot.collidedHorizontally && bot.motionY < 0.30D) {
                bot.motionY = 0.30D;
            } else if (!bot.isSwimming() && bot.motionY < 0.08D) {
                bot.motionY += 0.04D;
            }
        } else if (!AquaAcrobaticsCompat.isLoaded() || !bot.isSwimming()) {
            double dy = cruiseY - bot.posY;
            if (dy > 0.30D && bot.posY < col.surfaceY() - 0.85D) {
                if (bot.motionY < 0.08D) {
                    bot.motionY += 0.035D;
                }
            } else if (dy < -0.25D && bot.motionY > -0.10D) {
                bot.motionY -= 0.025D;
            }
        } else if (!exitingToDryShore && bot.posY > col.surfaceY() - 0.65D && bot.motionY > -0.05D) {
            bot.motionY = Math.min(bot.motionY, -0.05D);
        }

        if (stuckTicks >= WATER_SCAFFOLD_STUCK_TICKS
                && bot.world instanceof WorldServer ws
                && AutomataConfig.allowTerrainModificationInPathing
                && bot.getTaskConfig().isAllowScaffolding()) {
            BlockPos waterEscape = new BlockPos(stepX, stepY - 1, stepZ);
            if (ws.isBlockLoaded(waterEscape) && !CellClassifier.isSolidSupport(ws, waterEscape)) {
                placementService.tryPlaceBlockLegit(ws, bot, movement, waterEscape, false, false);
            }
        }
    }
}
