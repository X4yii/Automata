package com.x4yi.automata.coordination;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SquadCoordinationFixTest {

    @Test
    void roundRobinAttackTurnsPreventStarvationAcrossThreeBots() {
        SquadBlackboard board = new SquadBlackboard();
        int targetId = 999;

        assertTrue(board.tryClaimAttackTurn(1, targetId, 10L, 12L, false));
        assertFalse(board.tryClaimAttackTurn(2, targetId, 10L, 12L, false));
        assertFalse(board.tryClaimAttackTurn(3, targetId, 10L, 12L, false));

        board.releaseAttackTurn(1, targetId, 11L);
        assertFalse(board.tryClaimAttackTurn(1, targetId, 12L, 12L, false));
        assertTrue(board.tryClaimAttackTurn(2, targetId, 12L, 12L, false));

        board.releaseAttackTurn(2, targetId, 13L);
        assertFalse(board.tryClaimAttackTurn(1, targetId, 14L, 12L, false));
        assertFalse(board.tryClaimAttackTurn(2, targetId, 14L, 12L, false));
        assertTrue(board.tryClaimAttackTurn(3, targetId, 14L, 12L, false));
    }

    @Test
    void soloAttackerDoesNotSelfLockAfterReleasingTurn() {
        SquadBlackboard board = new SquadBlackboard();
        assertTrue(board.tryClaimAttackTurn(1, 500, 100L, 12L, false));
        board.releaseAttackTurn(1, 500, 101L);
        assertTrue(board.tryClaimAttackTurn(1, 500, 102L, 12L, false));
    }

    @Test
    void rejectedRangedToMeleeTransitionClearsStaleRangedClaim() {
        SquadBlackboard board = new SquadBlackboard();
        assertTrue(board.tryClaimTarget(1, 700, false, 4.0D, 1, 10L, 25L));
        assertTrue(board.tryClaimTarget(2, 700, true, 100.0D, 1, 10L, 25L));
        assertFalse(Double.isNaN(board.getAssignedRangedAngleRad(2, 700, 11L)));

        assertFalse(board.tryClaimTarget(2, 700, false, 9.0D, 1, 12L, 25L));
        assertTrue(Double.isNaN(board.getAssignedRangedAngleRad(2, 700, 12L)));
    }

    @Test
    void hazardZoneAlertStoresVerticalAltitude() {
        SquadBlackboard board = new SquadBlackboard();
        board.reportHazardZone(42, 10.0D, 64.0D, 20.0D, 1.0D, 0.0D, 2.5D, 100L, 15L);
        List<SquadBlackboard.HazardZoneAlert> alerts = board.getActiveHazardZones(105L);
        assertEquals(1, alerts.size());
        assertEquals(64.0D, alerts.get(0).posY(), 1.0E-6D);
    }

    @Test
    void attackTurnsRecoverCleanlyAfterWorldTimeRollback() {
        SquadBlackboard board = new SquadBlackboard();
        assertTrue(board.tryClaimAttackTurn(1, 888, 5000L, 12L, false));
        board.releaseAttackTurn(1, 888, 5001L);
        assertTrue(board.tryClaimAttackTurn(2, 888, 5L, 12L, false));
    }
}
