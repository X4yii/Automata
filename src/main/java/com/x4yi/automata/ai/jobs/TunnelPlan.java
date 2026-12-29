package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.HazardBlockClassifier;
import com.x4yi.automata.movement.TerrainBreaker;
import com.x4yi.automata.navigation.PathfindingSettings;

public final class TunnelPlan {

    public static final int MIN_LENGTH = 4;
    public static final int DEFAULT_LENGTH = 16;
    public static final int MIN_Y = 1;
    public static final int MAX_Y = 253;

    private final BlockPos origin;
    private final EnumFacing direction;
    private final int targetLength;
    private int currentStep;

    public TunnelPlan(BlockPos origin, EnumFacing direction, int requestedLength) {
        this.origin = origin.toImmutable();
        this.direction = direction != null && direction.getAxis().isHorizontal() ? direction : EnumFacing.NORTH;
        int maxLen = Math.max(MIN_LENGTH, AutomataConfig.tunnelMaxLength);
        this.targetLength = Math.max(MIN_LENGTH, Math.min(maxLen, requestedLength));
        this.currentStep = 0;
    }

    public static boolean isValidOriginY(int y) {
        return y >= MIN_Y && y <= MAX_Y;
    }

    public static int[] buildLengthOptions() {
        int max = Math.max(MIN_LENGTH, AutomataConfig.tunnelMaxLength);
        int q1 = Math.max(MIN_LENGTH, max / 8);
        int q2 = Math.max(q1 + 1, max / 4);
        int q3 = Math.max(q2 + 1, max / 2);
        return new int[] { Math.min(q1, max), Math.min(q2, max), Math.min(q3, max), max };
    }

    public BlockPos getOrigin() {
        return origin;
    }

    public EnumFacing getDirection() {
        return direction;
    }

    public int getTargetLength() {
        return targetLength;
    }

    public int getCurrentStep() {
        return currentStep;
    }

    public boolean isComplete() {
        return currentStep >= targetLength;
    }

    public void advanceStep() {
        currentStep++;
    }

    public BlockPos getStepFeetPos() {
        return origin.offset(direction, currentStep);
    }

    public BlockPos getStepHeadPos() {
        return getStepFeetPos().up();
    }

    public BlockPos getStandPos() {
        if (currentStep <= 0) {
            return origin.offset(direction.getOpposite());
        }
        return origin.offset(direction, currentStep - 1);
    }

    static boolean isStepSafe(
            WorldServer world, EntityAutomaton bot, BlockPos feet, BlockPos head, boolean canScaffold, long now) {
        if (!isCellBreakableAndSafe(world, bot, feet, now) || !isCellBreakableAndSafe(world, bot, head, now)) {
            return false;
        }
        BlockPos floor = feet.down();
        if (!world.isBlockLoaded(floor)) {
            return false;
        }
        IBlockState floorState = world.getBlockState(floor);
        if (HazardBlockClassifier.isDangerousFluid(floorState)
                || HazardBlockClassifier.isCustomFireBlock(world, floor, floorState)
                || HazardBlockClassifier.isDamagingContactBlock(world, floor, floorState)) {
            return false;
        }
        return floorState.getMaterial().isSolid() || canScaffold;
    }

    private static boolean isCellBreakableAndSafe(WorldServer world, EntityAutomaton bot, BlockPos pos, long now) {
        IBlockState state = world.getBlockState(pos);
        if (HazardBlockClassifier.isDangerousFluid(state)
                || HazardBlockClassifier.isCustomFireBlock(world, pos, state)
                || HazardBlockClassifier.isDamagingContactBlock(world, pos, state)) {
            return false;
        }
        if (world.isAirBlock(pos) || state.getCollisionBoundingBox(world, pos) == null) {
            return state.getMaterial() != Material.WATER;
        }
        return state.getBlockHardness(world, pos) >= 0.0F
                && !AutomataConfig.isBlockBlacklisted(state.getBlock())
                && ClaimProtectionCompat.canModifyBlock(world, bot, pos)
                && !TerrainBreaker.hasUnsafeBreakNeighbor(world, pos)
                && !TerrainBreaker.isRouteCriticalProtected(bot, pos, now);
    }

    @Nullable
    static BlockPos resolveNextTunnelBlock(WorldServer world, BlockPos head, BlockPos feet) {
        if (!world.isAirBlock(head) && world.getBlockState(head).getCollisionBoundingBox(world, head) != null) {
            return head;
        }
        if (!world.isAirBlock(feet) && world.getBlockState(feet).getCollisionBoundingBox(world, feet) != null) {
            return feet;
        }
        return null;
    }

    static void requestTunnelPath(AutomatonAIContext ctx, EntityAutomaton bot, BlockPos stand) {
        int scaffolds = EquipmentSelector.countScaffoldBlocks(bot);
        boolean allowBreak = AutomataConfig.allowTerrainModificationInPathing && ctx.getTaskConfig().isAllowBreakThrough();
        boolean allowScaffold = AutomataConfig.allowTerrainModificationInPathing
                && ctx.getTaskConfig().isAllowScaffolding() && scaffolds > 0;
        ctx.requestPathTo(stand, true, new PathfindingSettings(
                allowBreak, ctx.getTaskConfig().isAllowParkour(), allowScaffold,
                PathfindingSettings.DEFAULT_MAX_NODES, PathfindingSettings.DEFAULT_MAX_FALL,
                scaffolds, PathfindingSettings.DEFAULT_MAX_DURATION_NANOS, false));
    }
}
