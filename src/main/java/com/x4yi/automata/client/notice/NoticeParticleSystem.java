package com.x4yi.automata.client.notice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.x4yi.automata.client.notice.MainMenuNoticeLayout.Rect;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.WoodParticle;

public final class NoticeParticleSystem {

    private static final int PARTICLES_PER_SIGN = 12;
    private static final float GRAVITY_PX_PER_SEC_SQ = 240.0F;

    private final List<WoodParticle> particles = new ArrayList<>();

    public void clear() {
        particles.clear();
    }

    public void spawnWoodBurst(Rect signRect) {
        int cx = signRect.centerX();
        int cy = signRect.y() + signRect.height() / 2;
        int[] palette = NoticeSceneSpec.WOOD_PARTICLE_COLORS;
        for (int i = 0; i < PARTICLES_PER_SIGN; i++) {
            float angle = (float) (i * (Math.PI * 2.0D / PARTICLES_PER_SIGN)) + (i % 3) * 0.22F;
            float speed = 32.0F + (i % 4) * 18.0F;
            float px = cx + ((i % 4) - 1.5F) * (signRect.width() * 0.20F);
            float py = cy + ((i / 4) - 1.0F) * (signRect.height() * 0.22F);
            float vx = (float) Math.cos(angle) * speed;
            float vy = (float) Math.sin(angle) * speed * 0.6F - 45.0F;
            float size = 3.0F + (i % 3);
            int color = palette[i % palette.length];
            float maxLife = 0.42F + (i % 4) * 0.08F;
            particles.add(new WoodParticle(px, py, vx, vy, size, color, maxLife));
        }
    }

    public void update(float dt) {
        if (!Float.isFinite(dt) || dt <= 0.0F) {
            return;
        }
        for (int i = particles.size() - 1; i >= 0; i--) {
            WoodParticle wp = particles.get(i);
            wp.age += dt;
            if (wp.age >= wp.maxLife) {
                particles.remove(i);
                continue;
            }
            wp.x += wp.vx * dt;
            wp.y += wp.vy * dt;
            wp.vy += GRAVITY_PX_PER_SEC_SQ * dt;
        }
    }

    public List<WoodParticle> view() {
        return Collections.unmodifiableList(particles);
    }
}
