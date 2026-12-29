package com.x4yi.automata.movement.construction;

import java.util.EnumMap;

import net.minecraft.block.Block;
import net.minecraft.block.BlockBush;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockPressurePlate;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockTorch;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.movement.CellClassifier;

public final class ScaffoldPolicy {

    private static final EnumMap<ConstructionIntent, ScaffoldDisposition> INTENT_DISPOSITION_TABLE =
            new EnumMap<>(ConstructionIntent.class);

    static {
        INTENT_DISPOSITION_TABLE.put(ConstructionIntent.TRAVEL_SOLO, ScaffoldDisposition.RECLAIM_BEHIND);
        INTENT_DISPOSITION_TABLE.put(ConstructionIntent.REACH_TARGET, ScaffoldDisposition.RECLAIM_AFTER);
        INTENT_DISPOSITION_TABLE.put(ConstructionIntent.ESCAPE, ScaffoldDisposition.KEEP);
        INTENT_DISPOSITION_TABLE.put(ConstructionIntent.JOB_BUILD, ScaffoldDisposition.KEEP);
    }

    private ScaffoldPolicy() {}

    public static ScaffoldDisposition resolve(
            ConstructionIntent intent,
            boolean sharedRouteWithSquad,
            int blocksRemaining) {
        if (!AutomataConfig.enableScaffoldReclaim || sharedRouteWithSquad || intent == null) {
            return ScaffoldDisposition.KEEP;
        }
        ScaffoldDisposition base = INTENT_DISPOSITION_TABLE.getOrDefault(intent, ScaffoldDisposition.KEEP);
        if (base == ScaffoldDisposition.RECLAIM_BEHIND && blocksRemaining > AutomataConfig.scaffoldRestockTarget) {
            return ScaffoldDisposition.KEEP;
        }
        return base;
    }

    public static boolean isValidScaffoldBlock(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof ItemBlock itemBlock)) {
            return false;
        }
        Block block = itemBlock.getBlock();
        if (AutomataConfig.isBlockBlacklisted(block)) {
            return false;
        }
        if (block instanceof BlockFalling
                || block instanceof BlockSlab
                || block instanceof BlockContainer
                || block instanceof BlockTorch
                || block instanceof BlockBush
                || block instanceof BlockDoor
                || block instanceof BlockFenceGate
                || block instanceof BlockPressurePlate) {
            return false;
        }
        IBlockState defaultState = block.getDefaultState();
        if (block.hasTileEntity(defaultState)) {
            return false;
        }
        return defaultState.isFullCube() && defaultState.isOpaqueCube() && defaultState.getMaterial().isSolid();
    }

    public static boolean shouldReclaimItem(World world, EntityItem item, double bridgeSurfaceY) {
        if (item == null || item.isDead || item.getItem().isEmpty()) {
            return false;
        }
        if (!isValidScaffoldBlock(item.getItem())) {
            return false;
        }
        if (!isItemElevationSafe(item.posY, bridgeSurfaceY, AutomataConfig.scaffoldReclaimMaxItemDrop)) {
            return false;
        }
        if (item.motionY < -0.15D) {
            return false;
        }
        BlockPos below = new BlockPos(item.posX, item.posY - 0.25D, item.posZ);
        return world.isBlockLoaded(below) && CellClassifier.isSolidSupport(world, below);
    }

    public static boolean isItemElevationSafe(double itemY, double bridgeSurfaceY, double maxDrop) {
        return itemY >= bridgeSurfaceY - Math.max(0.0D, maxDrop);
    }
}
