package com.x4yi.automata.ai.jobs;

import javax.annotation.Nullable;

import net.minecraft.block.BlockSapling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.IPlantable;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.oredict.OreDictionary;

import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.FakePlayerService;

final class TreeSaplingHelper {

    private TreeSaplingHelper() {}

    static void tryReplantSapling(WorldServer world, EntityAutomaton bot, BlockPos logPos) {
        BlockPos soilPos = logPos.down();
        if (!world.isBlockLoaded(soilPos) || !world.isAirBlock(logPos) || !ClaimProtectionCompat.canModifyBlock(world, bot, logPos)) {
            return;
        }
        IBlockState soilState = world.getBlockState(soilPos);
        if (TreeScanner.isLogBlock(world, soilPos, soilState)) {
            return;
        }
        int saplingSlot = findSaplingSlot(bot);
        if (saplingSlot < 0) {
            return;
        }
        ItemStack stack = bot.getInventory().getCombinedInventory().getStackInSlot(saplingSlot);
        IPlantable plantable = extractPlantable(stack);
        if (plantable == null || !soilState.getBlock().canSustainPlant(soilState, world, soilPos, EnumFacing.UP, plantable)) {
            return;
        }
        if (EquipmentSelector.equipSlotInMainHand(bot, saplingSlot)) {
            EnumActionResult res = FakePlayerService.tryUseItemOnBlock(
                    world, bot, EnumHand.MAIN_HAND, soilPos, EnumFacing.UP, 0.5F, 1.0F, 0.5F);
            if (res == EnumActionResult.SUCCESS) {
                bot.swingArm(EnumHand.MAIN_HAND);
            }
        }
    }

    @Nullable
    static IPlantable extractPlantable(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        if (stack.getItem() instanceof IPlantable plantable) {
            return plantable;
        }
        if (stack.getItem() instanceof ItemBlock itemBlock && itemBlock.getBlock() instanceof IPlantable plantable) {
            return plantable;
        }
        return null;
    }

    static boolean isSaplingStack(ItemStack stack) {
        if (extractPlantable(stack) == null) {
            return false;
        }
        int saplingId = OreDictionary.getOreID("treeSapling");
        for (int id : OreDictionary.getOreIDs(stack)) {
            if (id == saplingId) {
                return true;
            }
        }
        return stack.getItem() instanceof ItemBlock itemBlock && itemBlock.getBlock() instanceof BlockSapling;
    }

    private static int findSaplingSlot(EntityAutomaton bot) {
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (isSaplingStack(inv.getStackInSlot(i))) {
                return i;
            }
        }
        return -1;
    }
}
