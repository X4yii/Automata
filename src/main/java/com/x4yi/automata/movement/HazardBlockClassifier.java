package com.x4yi.automata.movement;

import net.minecraft.block.Block;
import net.minecraft.block.BlockCactus;
import net.minecraft.block.BlockFire;
import net.minecraft.block.BlockMagma;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.IFluidBlock;

import com.x4yi.automata.entity.EntityAutomaton;

public final class HazardBlockClassifier {

    public static final int DANGEROUS_FLUID_TEMP_KELVIN = 450;

    private HazardBlockClassifier() {}

    public static boolean isCustomFireBlock(World world, BlockPos pos, IBlockState state) {
        Block block = state.getBlock();
        Material mat = state.getMaterial();
        if (mat == Material.FIRE || block instanceof BlockFire) {
            return true;
        }
        return block.isBurning(world, pos);
    }

    public static boolean isDangerousFluid(IBlockState state) {
        Material mat = state.getMaterial();
        if (mat == Material.LAVA) {
            return true;
        }
        if (mat == Material.WATER) {
            return false;
        }
        Block block = state.getBlock();
        if (block instanceof IFluidBlock fluidBlock) {
            Fluid fluid = fluidBlock.getFluid();
            if (fluid == null || fluid != FluidRegistry.WATER) {
                return true;
            }
            return fluid.getTemperature() >= DANGEROUS_FLUID_TEMP_KELVIN;
        }
        if (mat.isLiquid()) {
            Fluid fluid = FluidRegistry.lookupFluidForBlock(block);
            return fluid == null || fluid != FluidRegistry.WATER || fluid.getTemperature() >= DANGEROUS_FLUID_TEMP_KELVIN;
        }
        return false;
    }

    public static boolean isDamagingContactBlock(World world, BlockPos pos, IBlockState state) {
        Block block = state.getBlock();
        return block instanceof BlockMagma
                || block instanceof BlockCactus
                || isCustomFireBlock(world, pos, state)
                || isDangerousFluid(state);
    }

    public static boolean isBotInDangerousFluidOrFire(EntityAutomaton bot) {
        if (bot.isInLava()) {
            return true;
        }
        World world = bot.world;
        BlockPos feet = bot.getPosition();
        if (!world.isBlockLoaded(feet)) {
            return false;
        }
        IBlockState feetState = world.getBlockState(feet);
        if (isDamagingContactBlock(world, feet, feetState)) {
            return true;
        }
        BlockPos head = feet.up();
        if (world.isBlockLoaded(head)) {
            IBlockState headState = world.getBlockState(head);
            if (isCustomFireBlock(world, head, headState) || isDangerousFluid(headState)) {
                return true;
            }
        }
        BlockPos below = feet.down();
        if (world.isBlockLoaded(below)) {
            IBlockState belowState = world.getBlockState(below);
            if (belowState.getBlock() instanceof BlockMagma || isCustomFireBlock(world, below, belowState)) {
                return true;
            }
        }
        if (bot.hurtTime > 0 && (feetState.getMaterial().isLiquid() || feetState.getBlock() instanceof IFluidBlock)
                && feetState.getMaterial() != Material.WATER) {
            return true;
        }
        return false;
    }
}
