package com.x4yi.automata.client.notice;

final class NoticeEasing {

    private static final float BACK_OVERSHOOT = 1.70158F;

    private NoticeEasing() {}

    static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    static float easeOutCubic(float t) {
        float inv = 1.0F - t;
        return 1.0F - inv * inv * inv;
    }

    static float easeOutBack(float t) {
        float c3 = BACK_OVERSHOOT + 1.0F;
        float x = t - 1.0F;
        return 1.0F + c3 * x * x * x + BACK_OVERSHOOT * x * x;
    }
}
