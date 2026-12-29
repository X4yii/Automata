package com.x4yi.automata.ai.jobs;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.TerrainBreaker;

public final class TargetScorer {

    private static final int MAX_OBSTACLE_SAMPLES = 6;

    private TargetScorer() {}

    public static double score(WorldServer world, EntityAutomaton bot, BlockPos candidate) {
        double dx = (candidate.getX() + 0.5D) - bot.posX;
        double dy = (candidate.getY() + 0.5D) - (bot.posY + bot.getEyeHeight());
        double dz = (candidate.getZ() + 0.5D) - bot.posZ;
        int obstacles = countSolidBlocksOnSegment(world, bot, candidate);
        return scoreComponents(dx, dy, dz, obstacles);
    }

    public static double scoreComponents(double dx, double dy, double dz, int solidObstacles) {
        double horizSq = dx * dx + dz * dz;
        double vertPenalty = AutomataConfig.targetScoreVerticalWeight * dy * dy;
        double obstaclePenalty = Math.max(0, solidObstacles) * AutomataConfig.targetScoreObstacleWeight;
        return horizSq + vertPenalty + obstaclePenalty;
    }

    public static int countSolidBlocksOnSegment(WorldServer world, EntityAutomaton bot, BlockPos target) {
        double startX = bot.posX;
        double startY = bot.posY + bot.getEyeHeight();
        double startZ = bot.posZ;
        double endX = target.getX() + 0.5D;
        double endY = target.getY() + 0.5D;
        double endZ = target.getZ() + 0.5D;
        int obstacles = 0;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        int lastX = Integer.MIN_VALUE;
        int lastY = Integer.MIN_VALUE;
        int lastZ = Integer.MIN_VALUE;
        for (int i = 1; i <= MAX_OBSTACLE_SAMPLES; i++) {
            double t = i / (double) (MAX_OBSTACLE_SAMPLES + 1);
            int px = (int) Math.floor(startX + (endX - startX) * t);
            int py = (int) Math.floor(startY + (endY - startY) * t);
            int pz = (int) Math.floor(startZ + (endZ - startZ) * t);
            if (px == lastX && py == lastY && pz == lastZ) {
                continue;
            }
            lastX = px;
            lastY = py;
            lastZ = pz;
            if (px == target.getX() && py == target.getY() && pz == target.getZ()) {
                continue;
            }
            probe.setPos(px, py, pz);
            if (!world.isBlockLoaded(probe)) {
                obstacles++;
                continue;
            }
            IBlockState state = world.getBlockState(probe);
            if (!world.isAirBlock(probe) && state.getCollisionBoundingBox(world, probe) != null) {
                obstacles++;
            }
        }
        return obstacles;
    }

    public static boolean hasExposedOrShallowAccess(
            WorldServer world,
            EntityAutomaton bot,
            BlockPos ore,
            int maxDigDepth) {
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos neighbor = ore.offset(face);
            if (!world.isBlockLoaded(neighbor)) {
                continue;
            }
            IBlockState state = world.getBlockState(neighbor);
            if (world.isAirBlock(neighbor) || state.getCollisionBoundingBox(world, neighbor) == null) {
                return true;
            }
        }
        if (maxDigDepth <= 0) {
            return false;
        }
        for (EnumFacing face : EnumFacing.HORIZONTALS) {
            boolean allBreakable = true;
            for (int step = 1; step <= maxDigDepth; step++) {
                BlockPos cover = ore.offset(face, step);
                if (!world.isBlockLoaded(cover)) {
                    allBreakable = false;
                    break;
                }
                IBlockState coverState = world.getBlockState(cover);
                if (world.isAirBlock(cover) || coverState.getCollisionBoundingBox(world, cover) == null) {
                    return true;
                }
                if (coverState.getBlockHardness(world, cover) < 0.0F
                        || AutomataConfig.isBlockBlacklisted(coverState.getBlock())
                        || !ClaimProtectionCompat.canModifyBlock(world, bot, cover)
                        || TerrainBreaker.hasUnsafeBreakNeighbor(world, cover)) {
                    allBreakable = false;
                    break;
                }
            }
            if (allBreakable) {
                BlockPos beyond = ore.offset(face, maxDigDepth + 1);
                if (world.isBlockLoaded(beyond)) {
                    IBlockState beyondState = world.getBlockState(beyond);
                    if (world.isAirBlock(beyond) || beyondState.getCollisionBoundingBox(world, beyond) == null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
