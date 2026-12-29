package com.x4yi.automata.ai;

import java.util.function.Predicate;

import javax.annotation.Nullable;

import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.VanillaDoubleChestItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

import com.x4yi.automata.entity.EntityAutomaton;

final class LogisticsChestHelper {

    private static final double CHEST_INTERACT_EDGE_DIST = 1.25D;
    private static final double CHEST_INTERACT_VERTICAL_TOLERANCE = 1.6D;
    private static final double DIRECT_WALK_STAND_DIST_SQ = 6.25D;
    private static final float DIRECT_WALK_SPEED = 0.85F;

    private LogisticsChestHelper() {}

    static boolean areSameLogicalChest(World world, @Nullable BlockPos a, @Nullable BlockPos b) {
        if (a == null || b == null) {
            return false;
        }
        if (a.equals(b)) {
            return true;
        }
        BlockPos partner = findConnectedChestPartner(world, a);
        return partner != null && partner.equals(b);
    }

    static boolean moveWithinChestReach(AutomatonAIContext ctx, EntityAutomaton bot, BlockPos chestPos) {
        World world = ctx.getWorld();
        if (isWithinChestReach(bot.posX, bot.posY, bot.posZ, world, chestPos)) {
            return true;
        }
        BlockPos stand = findChestStandingSpot(world, bot, chestPos);
        if (stand != null && bot.getDistanceSqToCenter(stand) <= DIRECT_WALK_STAND_DIST_SQ) {
            ctx.getMovement().moveDirectlyToward(stand.getX() + 0.5D, stand.getZ() + 0.5D, DIRECT_WALK_SPEED, false);
            return false;
        }
        ctx.requestPathTo(stand != null ? stand : chestPos, false);
        return false;
    }

    static boolean isWithinChestReach(double botX, double botY, double botZ, @Nullable World world, BlockPos chestPos) {
        if (isWithinOneBlockEdge(botX, botY, botZ, chestPos)) {
            return true;
        }
        if (world != null) {
            BlockPos partner = findConnectedChestPartner(world, chestPos);
            return partner != null && isWithinOneBlockEdge(botX, botY, botZ, partner);
        }
        return false;
    }

    static boolean isWithinOneBlockEdge(double botX, double botY, double botZ, BlockPos blockPos) {
        double dx = Math.max(0.0D, Math.max(blockPos.getX() - botX, botX - (blockPos.getX() + 1.0D)));
        double dz = Math.max(0.0D, Math.max(blockPos.getZ() - botZ, botZ - (blockPos.getZ() + 1.0D)));
        double dy = Math.abs(botY - blockPos.getY());
        return (dx * dx + dz * dz) <= (CHEST_INTERACT_EDGE_DIST * CHEST_INTERACT_EDGE_DIST)
                && dy <= CHEST_INTERACT_VERTICAL_TOLERANCE;
    }

    static int pullMatchingFromChest(
            EntityAutomaton bot, IItemHandler chest, Predicate<ItemStack> matcher, int maxItemsToPull) {
        if (maxItemsToPull <= 0) {
            return 0;
        }
        IItemHandlerModifiable botInv = bot.getInventory().getCombinedInventory();
        int pulled = 0;
        for (int i = 0; i < chest.getSlots() && pulled < maxItemsToPull; i++) {
            ItemStack simulated = chest.extractItem(i, maxItemsToPull - pulled, true);
            if (simulated.isEmpty() || !matcher.test(simulated)) {
                continue;
            }
            ItemStack remainder = ItemHandlerHelper.insertItemStacked(botInv, simulated, true);
            int fit = simulated.getCount() - remainder.getCount();
            if (fit > 0) {
                ItemStack extracted = chest.extractItem(i, fit, false);
                if (!extracted.isEmpty()) {
                    ItemStack leftover = ItemHandlerHelper.insertItemStacked(botInv, extracted, false);
                    pulled += extracted.getCount() - leftover.getCount();
                    if (!leftover.isEmpty()) {
                        ItemStack unreturned = ItemHandlerHelper.insertItemStacked(chest, leftover, false);
                        if (!unreturned.isEmpty()) {
                            bot.entityDropItem(unreturned, 0.0F);
                        }
                    }
                }
            }
        }
        return pulled;
    }

    @Nullable
    static BlockPos findConnectedChestPartner(World world, BlockPos pos) {
        if (!world.isBlockLoaded(pos)) {
            return null;
        }
        TileEntity te = world.getTileEntity(pos);
        if (te instanceof TileEntityChest chest) {
            chest.checkForAdjacentChests();
            if (chest.adjacentChestXNeg != null) return chest.adjacentChestXNeg.getPos();
            if (chest.adjacentChestXPos != null) return chest.adjacentChestXPos.getPos();
            if (chest.adjacentChestZNeg != null) return chest.adjacentChestZNeg.getPos();
            if (chest.adjacentChestZPos != null) return chest.adjacentChestZPos.getPos();
        }
        return null;
    }

    @Nullable
    private static BlockPos findChestStandingSpot(World world, EntityAutomaton bot, BlockPos chestPos) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        BlockPos[] anchors = new BlockPos[] { chestPos, findConnectedChestPartner(world, chestPos) };
        for (BlockPos anchor : anchors) {
            if (anchor == null) {
                continue;
            }
            for (int dy : new int[] { 0, -1, 1 }) {
                for (EnumFacing facing : EnumFacing.HORIZONTALS) {
                    BlockPos candidate = anchor.offset(facing).add(0, dy, 0);
                    if (!world.isBlockLoaded(candidate)
                            || !world.getBlockState(candidate.down()).getMaterial().isSolid()) {
                        continue;
                    }
                    if (!world.isAirBlock(candidate)
                            && world.getBlockState(candidate).getCollisionBoundingBox(world, candidate) != null) {
                        continue;
                    }
                    if (!world.isAirBlock(candidate.up())
                            && world.getBlockState(candidate.up()).getCollisionBoundingBox(world, candidate.up()) != null) {
                        continue;
                    }
                    double d = bot.getDistanceSqToCenter(candidate);
                    if (d < bestDistSq) {
                        bestDistSq = d;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    @Nullable
    static IItemHandler resolveItemHandler(World world, BlockPos pos, boolean forInsert) {
        if (world == null || pos == null || !world.isBlockLoaded(pos)) {
            return null;
        }
        return resolveItemHandler(world.getTileEntity(pos), forInsert);
    }

    @Nullable
    static IItemHandler resolveItemHandler(TileEntity te, boolean forInsert) {
        if (te == null) {
            return null;
        }
        if (te instanceof TileEntityChest chest) {
            VanillaDoubleChestItemHandler doubleHandler = VanillaDoubleChestItemHandler.get(chest);
            if (doubleHandler != null && doubleHandler != VanillaDoubleChestItemHandler.NO_ADJACENT_CHESTS_INSTANCE) {
                return doubleHandler;
            }
        }
        if (te.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null)) {
            IItemHandler handler = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, null);
            if (handler != null) {
                return handler;
            }
        }
        EnumFacing preferred = forInsert ? EnumFacing.UP : EnumFacing.DOWN;
        if (te.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, preferred)) {
            IItemHandler handler = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, preferred);
            if (handler != null) {
                return handler;
            }
        }
        for (EnumFacing face : EnumFacing.VALUES) {
            if (face != preferred && te.hasCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, face)) {
                IItemHandler handler = te.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, face);
                if (handler != null) {
                    return handler;
                }
            }
        }
        if (te instanceof ISidedInventory sided) {
            return new SidedInvWrapper(sided, preferred);
        }
        if (te instanceof IInventory inv) {
            return new InvWrapper(inv);
        }
        return null;
    }
}
