package com.x4yi.automata.client.notice;

import static com.x4yi.automata.client.notice.NoticeEasing.clamp;
import static com.x4yi.automata.client.notice.NoticeEasing.easeOutBack;
import static com.x4yi.automata.client.notice.NoticeEasing.easeOutCubic;
import static com.x4yi.automata.client.notice.NoticeEasing.lerp;

import java.util.List;

import com.x4yi.automata.client.notice.MainMenuNoticeLayout.ActorPose;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.LayoutBounds;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.WoodParticle;

public final class MainMenuNoticeAnimator {

    public enum Phase {
        HIDDEN,
        RUNNING_IN,
        PLACING_SIGNS,
        IDLE,
        BREAKING_SIGNS,
        RUNNING_OUT
    }

    private Phase phase = Phase.HIDDEN;
    private float phaseTime;
    private float totalTime;
    private boolean breakParticlesSpawned;
    private boolean dismissCompleted;
    private float signScale;
    private float signShakeX;
    private float signShakeY;
    private float buttonsAlpha;

    private final ActorPose leftActor = new ActorPose();
    private final ActorPose rightActor = new ActorPose();
    private final NoticeParticleSystem particleSystem = new NoticeParticleSystem();

    {
        rightActor.mirrorArm = true;
    }

    public void startEntrance(LayoutBounds layout) {
        if (layout == null) {
            return;
        }
        this.phase = Phase.RUNNING_IN;
        this.phaseTime = 0.0F;
        this.totalTime = 0.0F;
        this.breakParticlesSpawned = false;
        this.dismissCompleted = false;
        this.signScale = 0.0F;
        this.signShakeX = 0.0F;
        this.signShakeY = 0.0F;
        this.buttonsAlpha = 0.0F;
        this.particleSystem.clear();
        updateActorsAndSigns(0.0F, layout);
    }

    public void hideImmediately() {
        this.phase = Phase.HIDDEN;
        this.phaseTime = 0.0F;
        this.signScale = 0.0F;
        this.signShakeX = 0.0F;
        this.signShakeY = 0.0F;
        this.buttonsAlpha = 0.0F;
        this.particleSystem.clear();
    }

    public boolean triggerDismiss() {
        if (phase != Phase.IDLE) {
            return false;
        }
        this.phase = Phase.BREAKING_SIGNS;
        this.phaseTime = 0.0F;
        this.breakParticlesSpawned = false;
        this.buttonsAlpha = 0.0F;
        return true;
    }

    public void update(float rawDtSeconds, LayoutBounds layout) {
        if (phase == Phase.HIDDEN || !Float.isFinite(rawDtSeconds) || layout == null) {
            return;
        }
        float dt = clamp(rawDtSeconds, 0.0F, NoticeSceneSpec.MAX_DT_SECONDS);
        phaseTime += dt;
        totalTime += dt;

        particleSystem.update(dt);

        switch (phase) {
            case RUNNING_IN -> {
                if (phaseTime >= NoticeSceneSpec.RUN_IN_DURATION) {
                    phase = Phase.PLACING_SIGNS;
                    phaseTime = 0.0F;
                }
            }
            case PLACING_SIGNS -> {
                if (phaseTime >= NoticeSceneSpec.PLACE_DURATION) {
                    phase = Phase.IDLE;
                    phaseTime = 0.0F;
                }
            }
            case IDLE -> buttonsAlpha = clamp(buttonsAlpha + dt * 4.5F, 0.0F, 1.0F);
            case BREAKING_SIGNS -> {
                if (!breakParticlesSpawned && phaseTime >= NoticeSceneSpec.BREAK_DURATION * 0.48F) {
                    breakParticlesSpawned = true;
                    particleSystem.spawnWoodBurst(layout.leftSign());
                    particleSystem.spawnWoodBurst(layout.rightSign());
                }
                if (phaseTime >= NoticeSceneSpec.BREAK_DURATION) {
                    phase = Phase.RUNNING_OUT;
                    phaseTime = 0.0F;
                    signScale = 0.0F;
                    signShakeX = 0.0F;
                    signShakeY = 0.0F;
                }
            }
            case RUNNING_OUT -> {
                if (phaseTime >= NoticeSceneSpec.RUN_OUT_DURATION) {
                    phase = Phase.HIDDEN;
                    phaseTime = 0.0F;
                    dismissCompleted = true;
                    particleSystem.clear();
                    return;
                }
            }
            case HIDDEN -> {
                return;
            }
        }
        updateActorsAndSigns(dt, layout);
    }

    private void updateActorsAndSigns(float dt, LayoutBounds layout) {
        float baseScale = layout.actorBaseScale();
        float farScale = baseScale * NoticeSceneSpec.FAR_SCALE_RATIO;
        leftActor.breathPhase = totalTime * 2.4F;
        rightActor.breathPhase = totalTime * 2.4F + 1.3F;

        switch (phase) {
            case RUNNING_IN -> {
                float p = clamp(phaseTime / NoticeSceneSpec.RUN_IN_DURATION, 0.0F, 1.0F);
                float easedLeft = easeOutCubic(p);
                float easedRight = easeOutCubic(clamp((p - 0.08F) / 0.92F, 0.0F, 1.0F));
                leftActor.offsetX = (1.0F - easedLeft) * layout.leftEntryOffsetX();
                rightActor.offsetX = (1.0F - easedRight) * layout.rightEntryOffsetX();
                leftActor.offsetY = -Math.abs((float) Math.sin(totalTime * 15.0F)) * 3.0F * (1.0F - p * 0.6F);
                rightActor.offsetY = -Math.abs((float) Math.sin(totalTime * 15.0F + 1.1F)) * 3.0F * (1.0F - p * 0.6F);
                leftActor.scale = lerp(farScale, baseScale, easedLeft);
                rightActor.scale = lerp(farScale, baseScale, easedRight);
                leftActor.bodyYawDeg = lerp(62.0F, -18.0F, easedLeft);
                rightActor.bodyYawDeg = lerp(58.0F, 18.0F, easedRight);
                leftActor.limbPhase += dt * 15.5F;
                rightActor.limbPhase += dt * 15.5F;
                leftActor.limbAmount = lerp(1.0F, 0.15F, p);
                rightActor.limbAmount = lerp(1.0F, 0.15F, p);
                leftActor.bodyPitchDeg = NoticeSceneSpec.RUN_TILT_DEG * leftActor.limbAmount;
                rightActor.bodyPitchDeg = NoticeSceneSpec.RUN_TILT_DEG * rightActor.limbAmount;
                leftActor.armSwing = 0.0F;
                rightActor.armSwing = 0.0F;
                clearSigns();
            }
            case PLACING_SIGNS -> {
                float p = clamp(phaseTime / NoticeSceneSpec.PLACE_DURATION, 0.0F, 1.0F);
                resetStaticActors(0.0F, 0.0F, baseScale);
                leftActor.bodyYawDeg = -34.0F;
                rightActor.bodyYawDeg = 34.0F;
                float swing = (float) Math.sin(clamp(p / 0.65F, 0.0F, 1.0F) * Math.PI);
                leftActor.armSwing = swing;
                rightActor.armSwing = swing;
                signScale = easeOutBack(clamp((p - 0.22F) / 0.78F, 0.0F, 1.0F));
                signShakeX = 0.0F;
                signShakeY = 0.0F;
            }
            case IDLE -> {
                resetStaticActors((float) Math.sin(leftActor.breathPhase) * 0.6F,
                        (float) Math.sin(rightActor.breathPhase) * 0.6F, baseScale);
                leftActor.armSwing = 0.0F;
                rightActor.armSwing = 0.0F;
                signScale = 1.0F;
                signShakeX = 0.0F;
                signShakeY = 0.0F;
            }
            case BREAKING_SIGNS -> {
                float p = clamp(phaseTime / NoticeSceneSpec.BREAK_DURATION, 0.0F, 1.0F);
                resetStaticActors(0.0F, 0.0F, baseScale);
                leftActor.bodyYawDeg = -40.0F;
                rightActor.bodyYawDeg = 40.0F;
                float doubleSwing = (float) Math.abs(Math.sin(p * Math.PI * 2.0F));
                leftActor.armSwing = doubleSwing;
                rightActor.armSwing = doubleSwing;
                if (p < 0.55F) {
                    float intensity = 2.4F * (p / 0.55F);
                    signShakeX = (float) Math.sin(p * 75.0F) * intensity;
                    signShakeY = (float) Math.cos(p * 62.0F) * (intensity * 0.5F);
                    signScale = 1.0F - 0.12F * (p / 0.55F);
                } else {
                    float shrink = clamp((p - 0.55F) / 0.30F, 0.0F, 1.0F);
                    signScale = Math.max(0.0F, (1.0F - shrink) * 0.88F);
                    signShakeX = 0.0F;
                    signShakeY = 0.0F;
                }
            }
            case RUNNING_OUT -> {
                float p = clamp(phaseTime / NoticeSceneSpec.RUN_OUT_DURATION, 0.0F, 1.0F);
                float turnP = clamp(p / 0.22F, 0.0F, 1.0F);
                float runP = clamp((p - 0.12F) / 0.88F, 0.0F, 1.0F);
                float accel = runP * runP;
                leftActor.offsetX = accel * layout.leftEntryOffsetX();
                rightActor.offsetX = accel * layout.rightEntryOffsetX();
                leftActor.offsetY = -Math.abs((float) Math.sin(totalTime * 17.0F)) * 3.0F * runP;
                rightActor.offsetY = -Math.abs((float) Math.sin(totalTime * 17.0F + 1.0F)) * 3.0F * runP;
                leftActor.scale = lerp(baseScale, farScale, accel);
                rightActor.scale = lerp(baseScale, farScale, accel);
                leftActor.bodyYawDeg = lerp(-18.0F, -78.0F, turnP);
                rightActor.bodyYawDeg = lerp(18.0F, -78.0F, turnP);
                leftActor.limbPhase += dt * 17.5F;
                rightActor.limbPhase += dt * 17.5F;
                leftActor.limbAmount = lerp(0.2F, 1.0F, turnP);
                rightActor.limbAmount = lerp(0.2F, 1.0F, turnP);
                leftActor.bodyPitchDeg = NoticeSceneSpec.RUN_TILT_DEG * leftActor.limbAmount;
                rightActor.bodyPitchDeg = NoticeSceneSpec.RUN_TILT_DEG * rightActor.limbAmount;
                leftActor.armSwing = 0.0F;
                rightActor.armSwing = 0.0F;
                clearSigns();
            }
            case HIDDEN -> clearSigns();
        }
    }

    private void clearSigns() {
        signScale = 0.0F;
        signShakeX = 0.0F;
        signShakeY = 0.0F;
    }

    private void resetStaticActors(float leftY, float rightY, float baseScale) {
        leftActor.offsetX = 0.0F;
        rightActor.offsetX = 0.0F;
        leftActor.offsetY = leftY;
        rightActor.offsetY = rightY;
        leftActor.scale = baseScale;
        rightActor.scale = baseScale;
        leftActor.bodyYawDeg = -18.0F;
        rightActor.bodyYawDeg = 18.0F;
        leftActor.limbAmount = 0.0F;
        rightActor.limbAmount = 0.0F;
        leftActor.bodyPitchDeg = 0.0F;
        rightActor.bodyPitchDeg = 0.0F;
    }

    public int getBreakStage() {
        if (phase != Phase.BREAKING_SIGNS) {
            return -1;
        }
        float p = clamp(phaseTime / NoticeSceneSpec.BREAK_DURATION, 0.0F, 1.0F);
        float crack = clamp(p / NoticeSceneSpec.BREAK_CRACK_END_RATIO, 0.0F, 1.0F);
        return Math.min(NoticeSceneSpec.DESTROY_STAGE_COUNT - 1, (int) (crack * NoticeSceneSpec.DESTROY_STAGE_COUNT));
    }

    public Phase getPhase() { return phase; }

    public boolean isVisible() { return phase != Phase.HIDDEN; }

    public boolean areButtonsInteractive() { return phase == Phase.IDLE && buttonsAlpha > 0.25F; }

    public boolean isDismissCompleted() { return dismissCompleted; }

    public float getSignScale() { return signScale; }

    public float getSignShakeX() { return signShakeX; }

    public float getSignShakeY() { return signShakeY; }

    public float getButtonsAlpha() { return buttonsAlpha; }

    public ActorPose getLeftActor() { return leftActor; }

    public ActorPose getRightActor() { return rightActor; }

    public List<WoodParticle> getParticles() { return particleSystem.view(); }
}
