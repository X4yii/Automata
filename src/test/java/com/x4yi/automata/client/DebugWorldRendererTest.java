package com.x4yi.automata.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DebugWorldRendererTest {

    @Test
    void computesDeterministicAndDistinctColorsPerBot() {
        float[] c1 = new float[3];
        float[] c1Again = new float[3];
        float[] c2 = new float[3];

        DebugWorldRenderer.computeBotColor(1, c1);
        DebugWorldRenderer.computeBotColor(1, c1Again);
        DebugWorldRenderer.computeBotColor(2, c2);

        assertEquals(c1[0], c1Again[0], 1e-6F);
        assertEquals(c1[1], c1Again[1], 1e-6F);
        assertEquals(c1[2], c1Again[2], 1e-6F);

        float diff = Math.abs(c1[0] - c2[0]) + Math.abs(c1[1] - c2[1]) + Math.abs(c1[2] - c2[2]);
        assertTrue(diff > 0.35F, "Consecutive bot IDs should produce clearly distinct colors");
    }
}
