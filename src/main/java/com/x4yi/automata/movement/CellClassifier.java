package com.x4yi.automata.movement;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockTrapDoor;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.navigation.BlockCellType;

public final class CellClassifier {

    private static final double PASSABLE_LAYER_MAX_Y = 0.1875D;
    private static final double LOW_SOLID_MAX_Y = 0.75D;
    private static final int MAX_PURE_STATE_CACHE = 4096;
    private static final Map<IBlockState, Byte> PURE_STATE_CACHE = new ConcurrentHashMap<>(512);

    private CellClassifier() {}

    public static void clearCache() {
        PURE_STATE_CACHE.clear();
    }

    public static byte classify(World world, BlockPos pos, IBlockState state) {
        Material mat = state.getMaterial();
        if (mat == Material.AIR) {
            return BlockCellType.AIR;
        }
        if (mat == Material.LAVA
                || mat == Material.FIRE
                || mat == Material.WEB
                || HazardBlockClassifier.isDangerousFluid(state)
                || HazardBlockClassifier.isCustomFireBlock(world, pos, state)) {
            return BlockCellType.HAZARD;
        }
        if (mat == Material.WATER) {
            if (com.x4yi.automata.compat.AquaAcrobaticsCompat.isLoaded()
                    && com.x4yi.automata.compat.AquaAcrobaticsCompat.isDownwardDragBubbleColumn(state)) {
                return BlockCellType.HAZARD;
            }
            return BlockCellType.WATER;
        }
        if (state.getBlock().isLadder(state, world, pos, null)) {
            return BlockCellType.AIR;
        }
        if (isDoorOrGate(state) && mat != Material.IRON) {
            IBlockState actual = state.getBlock() instanceof BlockDoor ? state.getActualState(world, pos) : state;
            net.minecraft.block.properties.PropertyBool openProp =
                    actual.getBlock() instanceof BlockDoor ? BlockDoor.OPEN : BlockFenceGate.OPEN;
            if (actual.getPropertyKeys().contains(openProp)) {
                return Boolean.TRUE.equals(actual.getValue(openProp))
                        ? BlockCellType.AIR
                        : BlockCellType.DOOR_CLOSED;
            }
        }
        if (state.getBlock() instanceof BlockTrapDoor
                && state.getPropertyKeys().contains(BlockTrapDoor.OPEN)
                && state.getPropertyKeys().contains(BlockTrapDoor.HALF)) {
            if (Boolean.TRUE.equals(state.getValue(BlockTrapDoor.OPEN))) {
                return BlockCellType.AIR;
            }
            if (state.getBlockHardness(world, pos) < 0.0F || AutomataConfig.isBlockBlacklisted(state.getBlock())) {
                return BlockCellType.UNBREAKABLE;
            }
            return state.getValue(BlockTrapDoor.HALF) == BlockTrapDoor.DoorHalf.TOP
                    ? BlockCellType.SOLID
                    : BlockCellType.LOW_SOLID;
        }
        if (state.isFullCube() && state.isOpaqueCube() && !state.getBlock().hasTileEntity(state)) {
            Byte cached = PURE_STATE_CACHE.get(state);
            if (cached != null) {
                return cached;
            }
            byte computed = classifyUncached(world, pos, state);
            if (PURE_STATE_CACHE.size() < MAX_PURE_STATE_CACHE) {
                PURE_STATE_CACHE.putIfAbsent(state, computed);
            }
            return computed;
        }
        return classifyUncached(world, pos, state);
    }

    private static byte classifyUncached(World world, BlockPos pos, IBlockState state) {
        byte base = classifyCollisionBox(state.getCollisionBoundingBox(world, pos));
        if ((base == BlockCellType.SOLID || base == BlockCellType.LOW_SOLID)
                && (state.getBlockHardness(world, pos) < 0.0F
                        || AutomataConfig.isBlockBlacklisted(state.getBlock()))) {
            return BlockCellType.UNBREAKABLE;
        }
        return base;
    }

    public static byte classifyCollisionBox(@Nullable AxisAlignedBB box) {
        if (box == null || box.maxY <= PASSABLE_LAYER_MAX_Y || box.maxX - box.minX <= 0.0D || box.maxZ - box.minZ <= 0.0D) {
            return BlockCellType.AIR;
        }
        if (box.maxY > 1.0D) {
            return BlockCellType.TALL_OBSTACLE;
        }
        if (box.maxY < LOW_SOLID_MAX_Y) {
            return BlockCellType.LOW_SOLID;
        }
        return BlockCellType.SOLID;
    }

    public static boolean isSolidSupport(World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        byte cell = classify(world, pos, state);
        return cell == BlockCellType.SOLID
                || cell == BlockCellType.UNBREAKABLE
                || cell == BlockCellType.LOW_SOLID;
    }

    public static boolean isAir(World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        return classify(world, pos, state) == BlockCellType.AIR;
    }

    public static boolean isPassable(World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        byte cell = classify(world, pos, state);
        return cell == BlockCellType.AIR || cell == BlockCellType.WATER;
    }

    public static boolean isHazard(IBlockState state) {
        Material mat = state.getMaterial();
        return mat == Material.LAVA || mat == Material.FIRE || HazardBlockClassifier.isDangerousFluid(state);
    }

    public static boolean isDoorOrGate(IBlockState state) {
        return state.getBlock() instanceof BlockDoor || state.getBlock() instanceof BlockFenceGate;
    }
}

