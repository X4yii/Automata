package com.x4yi.automata.ai;

import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.coordination.SquadBlackboard.ExchangeStage;
import com.x4yi.automata.coordination.SquadBlackboard.ItemExchangeOffer;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquadSupplyServiceTest {

    @BeforeAll
    static void initBootstrap() {
        Bootstrap.register();
    }

    @Test
    void scoreWeaponRanksBetterSwordsAndRangedOverNonWeapons() {
        double diamondSword = SquadSupplyService.scoreWeapon(new ItemStack(Items.DIAMOND_SWORD));
        double woodSword = SquadSupplyService.scoreWeapon(new ItemStack(Items.WOODEN_SWORD));
        double bow = SquadSupplyService.scoreWeapon(new ItemStack(Items.BOW));
        double stick = SquadSupplyService.scoreWeapon(new ItemStack(Items.STICK));
        double empty = SquadSupplyService.scoreWeapon(ItemStack.EMPTY);

        assertTrue(diamondSword > woodSword);
        assertTrue(bow > 0.0D);
        assertTrue(woodSword > 0.0D);
        assertEquals(-1.0D, stick, 1e-6);
        assertEquals(-1.0D, empty, 1e-6);
    }

    @Test
    void scoreWeaponRejectsNearlyBrokenWeapon() {
        ItemStack almostBroken = new ItemStack(Items.IRON_SWORD);
        almostBroken.setItemDamage(almostBroken.getMaxDamage() - 1);
        assertEquals(-1.0D, SquadSupplyService.scoreWeapon(almostBroken), 1e-6);
    }

    @Test
    void squadBlackboardCoordinatesExchangeLifecycle() {
        SquadBlackboard board = new SquadBlackboard();
        BlockPos pos = new BlockPos(10, 64, 10);

        assertTrue(board.tryBeginExchange(1, 2, pos, 100L, 120L));
        assertFalse(board.tryBeginExchange(3, 2, pos, 105L, 120L));
        assertFalse(board.tryBeginExchange(1, 3, pos, 105L, 120L));

        ItemExchangeOffer receiverOffer = board.findExchangeForBot(2, 110L);
        assertNotNull(receiverOffer);
        assertEquals(ExchangeStage.APPROACHING, receiverOffer.stage());

        board.markExchangeDropped(1, 2, pos, 120L, 60L);
        ItemExchangeOffer dropped = board.findExchangeForBot(1, 125L);
        assertNotNull(dropped);
        assertEquals(ExchangeStage.DROPPED, dropped.stage());
        assertEquals(120L, dropped.droppedAtTick());

        board.completeExchange(1, 2);
        assertNull(board.findExchangeForBot(1, 130L));
        assertNull(board.findExchangeForBot(2, 130L));
    }

    @Test
    void shareAmountsUseFortyPercentRatioWithSafeMinimums() {
        assertEquals(51, SquadSupplyService.computeFoodShareAmount(128));
        assertEquals(26, SquadSupplyService.computeFoodShareAmount(64));
        assertEquals(4, SquadSupplyService.computeFoodShareAmount(10));
        assertEquals(1, SquadSupplyService.computeFoodShareAmount(2));
        assertEquals(0, SquadSupplyService.computeFoodShareAmount(1));

        assertEquals(26, SquadSupplyService.computeAmmoShareAmount(64));
        assertEquals(0, SquadSupplyService.computeAmmoShareAmount(8));
    }
}

