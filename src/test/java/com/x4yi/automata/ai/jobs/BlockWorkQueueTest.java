package com.x4yi.automata.ai.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.x4yi.automata.navigation.PackedPos;
import org.junit.jupiter.api.Test;

class BlockWorkQueueTest {

    @Test
    void supportsAppendPriorityInjectionLazySkipAndBoundedCapacity() {
        BlockWorkQueue queue = new BlockWorkQueue(16);
        long p1 = PackedPos.pack(1, 64, 1);
        long p2 = PackedPos.pack(2, 64, 1);
        long p3 = PackedPos.pack(3, 64, 1);
        long urgent = PackedPos.pack(1, 65, 1);

        assertTrue(queue.append(p1));
        assertTrue(queue.append(p2));
        assertTrue(queue.append(p3));
        assertEquals(3, queue.size());

        queue.pushPriority(urgent);
        assertEquals(4, queue.size());
        assertEquals(urgent, queue.peek());

        long selected = queue.pollNextValid(pos -> pos == p2 || pos == p3);
        assertEquals(p2, selected);
        assertEquals(1, queue.size());
        assertFalse(queue.isEmpty());

        assertEquals(p3, queue.poll());
        assertTrue(queue.isEmpty());
        assertEquals(Long.MIN_VALUE, queue.poll());
    }

    @Test
    void priorityPushOverwritesTailWhenFullWithoutGrowingMemory() {
        BlockWorkQueue queue = new BlockWorkQueue(16);
        for (int i = 0; i < 16; i++) {
            assertTrue(queue.append(PackedPos.pack(i, 64, 0)));
        }
        assertTrue(queue.isFull());
        assertFalse(queue.append(PackedPos.pack(99, 64, 0)));

        long urgent = PackedPos.pack(77, 70, 77);
        queue.pushPriority(urgent);
        assertEquals(16, queue.size());
        assertEquals(urgent, queue.peek());
    }

    @Test
    void copyToReadsWrappedQueueInFifoOrderWithoutMutating() {
        BlockWorkQueue queue = new BlockWorkQueue(16);
        for (int i = 0; i < 10; i++) {
            assertTrue(queue.append(PackedPos.pack(i, 64, 0)));
        }
        for (int i = 0; i < 6; i++) {
            queue.poll();
        }
        for (int i = 10; i < 18; i++) {
            assertTrue(queue.append(PackedPos.pack(i, 64, 0)));
        }

        long[] snapshot = new long[16];
        int copied = queue.copyTo(snapshot, 0, 12);
        assertEquals(12, copied);
        assertEquals(12, queue.size());
        for (int i = 0; i < 12; i++) {
            assertEquals(PackedPos.pack(6 + i, 64, 0), snapshot[i]);
        }
    }
}
