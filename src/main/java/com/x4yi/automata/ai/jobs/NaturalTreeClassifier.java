package com.x4yi.automata.ai.jobs;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBed;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFence;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockGlass;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockPlanks;
import net.minecraft.block.BlockSapling;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockStainedGlass;
import net.minecraft.block.BlockStainedGlassPane;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.BlockWall;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.IPlantable;

import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;

final class NaturalTreeClassifier {

    private static final int MAX_TREE_LOGS = 256;
    private static final int MIN_WIDTH_LIMIT = 3;
    private static final int MIN_HEIGHT_LIMIT = 6;
    private static final int MIN_HALF_SPAN = 2;
    private static final int LEAF_SEARCH_RADIUS = 3;
    private static final int LEAF_SAMPLE_TOP_BAND = 6;
    private static final int LEAF_SAMPLE_MIN_LOGS = 4;
    private static final int LEAF_VERTICAL_OFFSET = 2;
    private static final int MAX_HORIZONTAL_LOG_LOW_OFFSET = 2;

    private NaturalTreeClassifier() {}

    @Nullable
    static TreePlan classifyAndBuildPlan(
            WorldServer world,
            EntityAutomaton bot,
            BlockPos seed,
            @Nullable BlockPos pos1,
            @Nullable BlockPos pos2) {
        if (!world.isBlockLoaded(seed) || !TreeScanner.isLogBlock(world, seed, world.getBlockState(seed))) {
            return null;
        }
        int maxWidth = Math.max(MIN_WIDTH_LIMIT, AutomataConfig.maxNaturalTreeWidth);
        int maxHeight = Math.max(MIN_HEIGHT_LIMIT, AutomataConfig.maxNaturalTreeHeight);
        int halfSpan = Math.max(MIN_HALF_SPAN, maxWidth / 2);

        List<BlockPos> logs = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos start = seed.toImmutable();
        visited.add(start);
        queue.add(start);

        int minX = start.getX();
        int maxX = start.getX();
        int minY = start.getY();
        int maxY = start.getY();
        int minZ = start.getZ();
        int maxZ = start.getZ();

        while (!queue.isEmpty() && logs.size() < MAX_TREE_LOGS) {
            BlockPos cur = queue.poll();
            if (!world.isBlockLoaded(cur) || !ClaimProtectionCompat.canModifyBlock(world, bot, cur)) {
                continue;
            }
            IBlockState state = world.getBlockState(cur);
            if (!TreeScanner.isLogBlock(world, cur, state)) {
                continue;
            }
            if (Math.abs(cur.getX() - start.getX()) > halfSpan || Math.abs(cur.getZ() - start.getZ()) > halfSpan) {
                continue;
            }
            logs.add(cur);
            if (cur.getX() < minX) minX = cur.getX();
            if (cur.getX() > maxX) maxX = cur.getX();
            if (cur.getY() < minY) minY = cur.getY();
            if (cur.getY() > maxY) maxY = cur.getY();
            if (cur.getZ() < minZ) minZ = cur.getZ();
            if (cur.getZ() > maxZ) maxZ = cur.getZ();

            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        BlockPos next = cur.add(dx, dy, dz);
                        if (visited.add(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }

        if (logs.isEmpty() || !queue.isEmpty()) {
            return null;
        }
        int height = maxY - minY + 1;
        int spanX = maxX - minX + 1;
        int spanZ = maxZ - minZ + 1;
        if (height > maxHeight || spanX > maxWidth || spanZ > maxWidth) {
            return null;
        }

        boolean hasValidBase = false;
        BlockPos baseAnchor = null;
        for (BlockPos log : logs) {
            IBlockState state = world.getBlockState(log);
            if (isHorizontalLogAxis(state) && log.getY() < minY + MAX_HORIZONTAL_LOG_LOW_OFFSET) {
                return null;
            }
            if (hasAdjacentArtificialBlock(world, log)) {
                return null;
            }
            if (log.getY() == minY) {
                BlockPos below = log.down();
                if (world.isBlockLoaded(below) && isNaturalBaseSupport(world, below, world.getBlockState(below))) {
                    hasValidBase = true;
                    if (baseAnchor == null || log.getX() < baseAnchor.getX()
                            || (log.getX() == baseAnchor.getX() && log.getZ() < baseAnchor.getZ())) {
                        baseAnchor = log;
                    }
                }
            }
        }
        if (!hasValidBase || baseAnchor == null) {
            return null;
        }
        if (pos1 != null && pos2 != null && !TreeScanner.isWithinHorizontalBounds(baseAnchor, pos1, pos2)) {
            return null;
        }

        int leafCount = countNaturalDecayableLeaves(world, logs, minY, maxY);
        if (leafCount < AutomataConfig.minNaturalTreeLeaves) {
            return null;
        }

        Set<BlockPos> logSet = new HashSet<>(logs);
        BlockPos twoByTwoOrigin = findTwoByTwoOrigin(logSet, baseAnchor, minY);
        boolean twoByTwo = twoByTwoOrigin != null;
        BlockPos finalAnchor = twoByTwo ? twoByTwoOrigin : baseAnchor;
        return new TreePlan(logs, logSet, finalAnchor, minY, maxY, twoByTwo);
    }

    static boolean isHorizontalLogAxis(IBlockState state) {
        if (state.getPropertyKeys().contains(BlockLog.LOG_AXIS)) {
            BlockLog.EnumAxis axis = state.getValue(BlockLog.LOG_AXIS);
            return axis == BlockLog.EnumAxis.X || axis == BlockLog.EnumAxis.Z;
        }
        return false;
    }

    static boolean isNaturalDecayableLeaf(WorldServer world, BlockPos pos, IBlockState state) {
        if (!TreeScanner.isLeafBlock(world, pos, state)) {
            return false;
        }
        if (state.getPropertyKeys().contains(BlockLeaves.DECAYABLE)) {
            return Boolean.TRUE.equals(state.getValue(BlockLeaves.DECAYABLE));
        }
        return true;
    }

    static boolean isNaturalTreeSoil(WorldServer world, BlockPos soilPos, IBlockState soilState) {
        Block block = soilState.getBlock();
        if (Blocks.SAPLING instanceof IPlantable sapling
                && block.canSustainPlant(soilState, world, soilPos, EnumFacing.UP, sapling)) {
            return true;
        }
        Material mat = soilState.getMaterial();
        return mat == Material.GRASS || mat == Material.GROUND;
    }

    private static boolean isNaturalBaseSupport(WorldServer world, BlockPos belowPos, IBlockState belowState) {
        if (isNaturalTreeSoil(world, belowPos, belowState)) {
            return true;
        }
        return world.isAirBlock(belowPos) || belowState.getBlock() instanceof BlockSapling;
    }

    static boolean isArtificialStructureBlock(WorldServer world, BlockPos pos, IBlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.AIR || TreeScanner.isLogBlock(world, pos, state) || TreeScanner.isLeafBlock(world, pos, state)) {
            return false;
        }
        if (block.hasTileEntity(state)) {
            return true;
        }
        if (block instanceof BlockPlanks
                || block instanceof BlockStairs
                || block instanceof BlockSlab
                || block instanceof BlockDoor
                || block instanceof BlockTrapDoor
                || block instanceof BlockFence
                || block instanceof BlockFenceGate
                || block instanceof BlockWall
                || block instanceof BlockGlass
                || block instanceof BlockStainedGlass
                || block instanceof BlockStainedGlassPane
                || block instanceof BlockBed
                || block == Blocks.COBBLESTONE
                || block == Blocks.STONEBRICK
                || block == Blocks.BRICK_BLOCK
                || block == Blocks.NETHER_BRICK
                || block == Blocks.QUARTZ_BLOCK
                || block == Blocks.CONCRETE
                || block == Blocks.CONCRETE_POWDER
                || block == Blocks.STAINED_HARDENED_CLAY
                || block == Blocks.PURPUR_BLOCK
                || block == Blocks.PRISMARINE
                || block == Blocks.END_BRICKS) {
            return true;
        }
        Material mat = state.getMaterial();
        return mat == Material.WOOD || mat == Material.GLASS || mat == Material.CLOTH || mat == Material.IRON;
    }

    static boolean detectTwoByTwoTrunk(Set<BlockPos> logSet, BlockPos baseAnchor, int minY) {
        return findTwoByTwoOrigin(logSet, baseAnchor, minY) != null;
    }

    @Nullable
    static BlockPos findTwoByTwoOrigin(Set<BlockPos> logSet, BlockPos baseAnchor, int minY) {
        int bx = baseAnchor.getX();
        int bz = baseAnchor.getZ();
        for (int ox = -1; ox <= 0; ox++) {
            for (int oz = -1; oz <= 0; oz++) {
                int x0 = bx + ox;
                int z0 = bz + oz;
                boolean baseQuad = logSet.contains(new BlockPos(x0, minY, z0))
                        && logSet.contains(new BlockPos(x0 + 1, minY, z0))
                        && logSet.contains(new BlockPos(x0, minY, z0 + 1))
                        && logSet.contains(new BlockPos(x0 + 1, minY, z0 + 1));
                boolean upperQuad = logSet.contains(new BlockPos(x0, minY + 1, z0))
                        && logSet.contains(new BlockPos(x0 + 1, minY + 1, z0))
                        && logSet.contains(new BlockPos(x0, minY + 1, z0 + 1))
                        && logSet.contains(new BlockPos(x0 + 1, minY + 1, z0 + 1));
                if (baseQuad && upperQuad) {
                    return new BlockPos(x0, minY, z0);
                }
            }
        }
        return null;
    }

    private static boolean hasAdjacentArtificialBlock(WorldServer world, BlockPos logPos) {
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos neighbor = logPos.offset(face);
            if (!world.isBlockLoaded(neighbor)) {
                continue;
            }
            if (isArtificialStructureBlock(world, neighbor, world.getBlockState(neighbor))) {
                return true;
            }
        }
        return false;
    }

    private static int countNaturalDecayableLeaves(WorldServer world, List<BlockPos> logs, int minY, int maxY) {
        Set<BlockPos> counted = new HashSet<>();
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        int required = Math.max(1, AutomataConfig.minNaturalTreeLeaves);
        int sampleMinY = Math.max(minY, maxY - LEAF_SAMPLE_TOP_BAND);
        for (BlockPos log : logs) {
            if (log.getY() < sampleMinY && logs.size() > LEAF_SAMPLE_MIN_LOGS) {
                continue;
            }
            for (int dy = 0; dy <= LEAF_VERTICAL_OFFSET; dy++) {
                for (int dx = -LEAF_SEARCH_RADIUS; dx <= LEAF_SEARCH_RADIUS; dx++) {
                    for (int dz = -LEAF_SEARCH_RADIUS; dz <= LEAF_SEARCH_RADIUS; dz++) {
                        probe.setPos(log.getX() + dx, log.getY() + dy, log.getZ() + dz);
                        if (!world.isBlockLoaded(probe)) {
                            continue;
                        }
                        if (isNaturalDecayableLeaf(world, probe, world.getBlockState(probe))) {
                            counted.add(probe.toImmutable());
                            if (counted.size() >= required) {
                                return counted.size();
                            }
                        }
                    }
                }
            }
        }
        return counted.size();
    }
}
