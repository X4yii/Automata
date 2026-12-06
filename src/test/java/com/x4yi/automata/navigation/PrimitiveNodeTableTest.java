package com.x4yi.automata.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PrimitiveNodeTableTest {

    @Test
    void epochClearResetsEntriesInConstantTimeAndSupportsSingleProbeUpdate() {
        PrimitiveNodeTable table = new PrimitiveNodeTable(64);
        long k1 = PackedPos.pack(10, 64, 10);
        long k2 = PackedPos.pack(11, 64, 10);

        int slot1 = table.findOrInsertSlot(k1);
        assertEquals(PrimitiveNodeTable.STATE_EMPTY, table.getState(slot1));
        table.updateSlot(slot1, k1, 1.5F, PathNodeAction.WALK, PrimitiveNodeTable.STATE_OPEN, (short) 2);
        assertEquals(PrimitiveNodeTable.STATE_OPEN, table.getState(slot1));
        assertEquals(1.5F, table.getGScore(slot1), 1.0E-5F);
        assertEquals(2, table.getScaffoldsUsed(slot1));

        int sameSlot = table.findOrInsertSlot(k1);
        assertEquals(slot1, sameSlot);
        table.setClosed(sameSlot);
        assertEquals(PrimitiveNodeTable.STATE_CLOSED, table.getState(sameSlot));

        table.clear();
        assertTrue(table.findSlot(k1) < 0);
        assertEquals(PrimitiveNodeTable.STATE_EMPTY, table.getState(slot1));

        int slot2 = table.findOrInsertSlot(k2);
        assertEquals(PrimitiveNodeTable.STATE_EMPTY, table.getState(slot2));
        table.updateSlot(slot2, k2, 3.0F, PathNodeAction.WALK, PrimitiveNodeTable.STATE_OPEN, (short) 0);
        assertEquals(slot2, table.findSlot(k2));
        assertEquals(3.0F, table.getGScore(slot2), 1.0E-5F);
    }
}
