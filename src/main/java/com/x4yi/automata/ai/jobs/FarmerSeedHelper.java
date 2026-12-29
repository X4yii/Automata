package com.x4yi.automata.ai.jobs;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCrops;
import net.minecraft.block.BlockNetherWart;
import net.minecraft.block.BlockSapling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Items;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.items.IItemHandler;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.entity.EntityAutomaton;

final class FarmerSeedHelper {

    private static final int BONE_MEAL_META = 15;

    private FarmerSeedHelper() {}

    static boolean plantInterleavedSeed(
            AutomatonAIContext ctx,
            WorldServer world,
            BlockPos soil,
            JobBlockSupport.AreaBounds bounds) {
        IItemHandler inv = ctx.getAutomaton().getInventory().getCombinedInventory();
        List<String> distinctKeys = collectDistinctPlantableKeys(world, soil, inv);
        if (distinctKeys.isEmpty()) {
            return false;
        }
        BlockPos plantPos = soil.up();
        int rowIndex = computeRowIndex(plantPos.getX(), plantPos.getZ(), bounds.minX(), bounds.maxX(), bounds.minZ(), bounds.maxZ());
        Set<String> neighborCropKeys = collectNeighborCropKeys(world, plantPos);
        int chosenIdx = selectInterleavedSeedIndex(rowIndex, distinctKeys, neighborCropKeys);
        if (chosenIdx < 0) {
            return false;
        }
        String chosenKey = distinctKeys.get(chosenIdx);
        return JobBlockSupport.useMatchingInventoryItemOnFace(
                ctx, soil, EnumFacing.UP, stack -> isPlantableKey(stack, chosenKey));
    }

    private static List<String> collectDistinctPlantableKeys(WorldServer world, BlockPos soil, IItemHandler inv) {
        List<String> keys = new ArrayList<>();
        IBlockState soilState = world.getBlockState(soil);
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (!isFarmSeed(stack)) {
                continue;
            }
            IPlantable plantable = (IPlantable) stack.getItem();
            if (!soilState.getBlock().canSustainPlant(soilState, world, soil, EnumFacing.UP, plantable)) {
                continue;
            }
            String key = getPlantableKey(stack);
            if (key != null && !keys.contains(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    private static Set<String> collectNeighborCropKeys(WorldServer world, BlockPos plantPos) {
        Set<String> neighbors = new HashSet<>();
        for (EnumFacing face : EnumFacing.HORIZONTALS) {
            BlockPos adj = plantPos.offset(face);
            if (!world.isBlockLoaded(adj)) {
                continue;
            }
            Block block = world.getBlockState(adj).getBlock();
            if (block instanceof BlockCrops || block instanceof BlockNetherWart) {
                ResourceLocation reg = block.getRegistryName();
                if (reg != null) {
                    neighbors.add(reg.toString());
                }
            }
        }
        return neighbors;
    }

    static int computeRowIndex(int x, int z, int minX, int maxX, int minZ, int maxZ) {
        return (maxX - minX) >= (maxZ - minZ) ? z : x;
    }

    static int selectInterleavedSeedIndex(int rowIndex, List<String> distinctKeys, Set<String> neighborCropKeys) {
        if (distinctKeys.isEmpty()) {
            return -1;
        }
        int preferred = Math.floorMod(rowIndex, distinctKeys.size());
        if (!neighborCropKeys.contains(distinctKeys.get(preferred))) {
            return preferred;
        }
        for (int i = 0; i < distinctKeys.size(); i++) {
            int candidate = (preferred + i) % distinctKeys.size();
            if (!neighborCropKeys.contains(distinctKeys.get(candidate))) {
                return candidate;
            }
        }
        return preferred;
    }

    @Nullable
    private static String getPlantableKey(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof IPlantable plantable)) {
            return null;
        }
        IBlockState plantState = plantable.getPlant(null, BlockPos.ORIGIN);
        if (plantState != null && plantState.getBlock().getRegistryName() != null) {
            return plantState.getBlock().getRegistryName().toString();
        }
        ResourceLocation itemReg = stack.getItem().getRegistryName();
        return itemReg == null ? null : itemReg.toString();
    }

    private static boolean isPlantableKey(ItemStack stack, String targetKey) {
        return isFarmSeed(stack) && targetKey.equals(getPlantableKey(stack));
    }

    static boolean isFarmSeed(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() == Items.REEDS) {
            return true;
        }
        if (stack.getItem() instanceof IPlantable && !(stack.getItem() instanceof ItemBlock)) {
            return true;
        }
        return stack.getItem() instanceof ItemBlock ib
                && ib.getBlock() instanceof IPlantable
                && !(ib.getBlock() instanceof BlockSapling);
    }

    static boolean hasPlantableSeed(IItemHandler inv) {
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isFarmSeed(inv.getStackInSlot(i))) {
                return true;
            }
        }
        return false;
    }

    static boolean hasBoneMeal(IItemHandler inv) {
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isBoneMeal(inv.getStackInSlot(i))) {
                return true;
            }
        }
        return false;
    }

    static boolean isBoneMeal(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() == Items.DYE && stack.getMetadata() == BONE_MEAL_META;
    }

    static boolean hasHoe(EntityAutomaton bot) {
        if (EquipmentSelector.isHoe(bot.getHeldItemMainhand())) {
            return true;
        }
        IItemHandler inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (EquipmentSelector.isHoe(inv.getStackInSlot(i))) {
                return true;
            }
        }
        return false;
    }
}
