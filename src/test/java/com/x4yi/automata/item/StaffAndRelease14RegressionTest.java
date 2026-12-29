package com.x4yi.automata.item;

import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.ai.AutomatonRecallController;
import com.x4yi.automata.ai.jobs.FarmerJob;
import com.x4yi.automata.ai.jobs.JobBlockSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaffAndRelease14RegressionTest {

    @Test
    void staffInstructionRejectsCorruptNbtAndClampsBounds() {
        assertNull(StaffInstruction.readFromNBT(null));
        assertNull(StaffInstruction.readFromNBT(new NBTTagCompound()));

        StaffInstruction clamped = new StaffInstruction(
                -5, StaffInstruction.Type.DELIVER_ITEM, null, -100, true, false, "  alpha_squad_with_a_very_long_name_exceeding_limit  ");
        assertEquals(1, clamped.getId());
        assertEquals(StaffInstruction.AMOUNT_ALL, clamped.getAmount());
        assertEquals(32, clamped.getSquadFilter().length());

        StaffInstruction upper = new StaffInstruction(
                9, StaffInstruction.Type.DELIVER_ITEM, null, Integer.MAX_VALUE, false, true, null);
        assertEquals(2304, upper.getAmount());
        assertEquals("", upper.getSquadFilter());

        NBTTagCompound tag = upper.writeToNBT();
        StaffInstruction roundTrip = StaffInstruction.readFromNBT(tag);
        assertEquals(9, roundTrip.getId());
        assertEquals(2304, roundTrip.getAmount());
        assertFalse(roundTrip.isMatchMeta());
        assertTrue(roundTrip.isDropAllExceptEquipped());
    }

    @Test
    void recallControllerWaits60sAfterArrivalAndPausesWhileGuiOpen() {
        AutomatonRecallController controller = new AutomatonRecallController();
        UUID owner = UUID.randomUUID();
        controller.startRecall(owner, 100L);
        assertEquals(AutomatonRecallController.State.APPROACHING, controller.getState());

        assertTrue(controller.stepState(500L, true, 100.0D, false));
        assertEquals(AutomatonRecallController.State.APPROACHING, controller.getState());

        assertTrue(controller.stepState(600L, true, 16.0D, false));
        assertEquals(AutomatonRecallController.State.WAITING, controller.getState());
        assertEquals(AutomatonRecallController.WAIT_DURATION_TICKS, controller.getWaitRemainingTicks());

        assertTrue(controller.stepState(1200L, true, 4.0D, true));
        assertEquals(AutomatonRecallController.WAIT_DURATION_TICKS, controller.getWaitRemainingTicks());

        assertTrue(controller.stepState(2399L, true, 4.0D, false));
        assertEquals(1L, controller.getWaitRemainingTicks());

        assertFalse(controller.stepState(2400L, true, 4.0D, false));
        assertEquals(AutomatonRecallController.State.INACTIVE, controller.getState());
    }

    @Test
    void recallControllerTimesOutApproachAndCancelsOnDimensionChange() {
        AutomatonRecallController controller = new AutomatonRecallController();
        UUID owner = UUID.randomUUID();
        controller.startRecall(owner, 0L);
        assertFalse(controller.stepState(AutomatonRecallController.APPROACH_TIMEOUT_TICKS, true, 2500.0D, false));
        assertEquals(AutomatonRecallController.State.INACTIVE, controller.getState());

        controller.startRecall(owner, 10L);
        assertFalse(controller.stepState(20L, false, 4.0D, false));
        assertEquals(AutomatonRecallController.State.INACTIVE, controller.getState());
    }

    @Test
    void farmerExpandsFlatBoundsByOneWithoutOverflowingWorldHeight() {
        JobBlockSupport.AreaBounds flat = new JobBlockSupport.AreaBounds(0, 64, 0, 10, 64, 10);
        JobBlockSupport.AreaBounds expanded = FarmerJob.expandFlatFarmBounds(flat);
        assertEquals(64, expanded.minY());
        assertEquals(65, expanded.maxY());
        assertEquals(10, expanded.maxX());
        assertEquals(10, expanded.maxZ());

        JobBlockSupport.AreaBounds ceiling = new JobBlockSupport.AreaBounds(0, 255, 0, 10, 255, 10);
        JobBlockSupport.AreaBounds unchanged = FarmerJob.expandFlatFarmBounds(ceiling);
        assertEquals(255, unchanged.maxY());
    }
}
