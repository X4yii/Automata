package com.x4yi.automata.compat;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockFarmland;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityFlying;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandlerItem;

public final class ModdedCapabilityHelper {

    private static final double AERIAL_DESCENT_TOLERANCE = -0.08D;

    private ModdedCapabilityHelper() {}

    public static boolean isWaterContainer(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.getItem() == Items.WATER_BUCKET) {
            return true;
        }
        if (CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY == null || FluidRegistry.WATER == null) {
            return false;
        }
        try {
            if (!stack.hasCapability(CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, null)) {
                return false;
            }
            ItemStack probe = stack;
            if (stack.getCount() > 1) {
                probe = stack.copy();
                probe.setCount(1);
            }
            IFluidHandlerItem handler = probe.getCapability(CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, null);
            if (handler == null) {
                return false;
            }
            FluidStack drained = handler.drain(new FluidStack(FluidRegistry.WATER, Fluid.BUCKET_VOLUME), false);
            return drained != null && drained.getFluid() == FluidRegistry.WATER && drained.amount >= Fluid.BUCKET_VOLUME;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isCultivatedFarmland(@Nullable World world, @Nullable BlockPos pos, @Nullable IBlockState state) {
        if (state == null) {
            return false;
        }
        Block block = state.getBlock();
        if (block == Blocks.FARMLAND || block instanceof BlockFarmland) {
            return true;
        }
        if (block != Blocks.DIRT && block != Blocks.GRASS && block != Blocks.SAND && block != Blocks.SOUL_SAND) {
            net.minecraft.util.ResourceLocation id = block.getRegistryName();
            if (id != null) {
                String path = id.getPath();
                return path.contains("farmland") || path.contains("tilled");
            }
        }
        return false;
    }

    public static boolean isAerialThreatKinematic(@Nullable EntityLivingBase target) {
        if (target == null || !target.isEntityAlive()) {
            return false;
        }
        if (target instanceof EntityFlying || target.hasNoGravity()) {
            return true;
        }
        if (target.onGround || target.isInWater() || target.motionY < AERIAL_DESCENT_TOLERANCE || target.world == null) {
            return false;
        }
        int bx = MathHelper.floor(target.posX);
        int by = MathHelper.floor(target.posY);
        int bz = MathHelper.floor(target.posZ);
        BlockPos.PooledMutableBlockPos cursor = BlockPos.PooledMutableBlockPos.retain(bx, by - 1, bz);
        try {
            if (by < 2 || !target.world.isBlockLoaded(cursor)) {
                return false;
            }
            if (!target.world.isAirBlock(cursor)) {
                return false;
            }
            cursor.setPos(bx, by - 2, bz);
            return target.world.isBlockLoaded(cursor) && target.world.isAirBlock(cursor);
        } finally {
            cursor.release();
        }
    }
}
