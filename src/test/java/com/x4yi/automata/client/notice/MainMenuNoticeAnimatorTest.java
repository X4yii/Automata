package com.x4yi.automata.client.notice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.x4yi.automata.client.notice.MainMenuNoticeLayout.LayoutBounds;

class MainMenuNoticeAnimatorTest {

    @Test
    void devNoticePolicyShowsOnlyForUndismissedVersionAndActiveSession() {
        assertTrue(DevNoticePolicy.shouldShowNotice("", "1.2.0", false));
        assertTrue(DevNoticePolicy.shouldShowNotice(null, "1.2.0", false));
        assertTrue(DevNoticePolicy.shouldShowNotice("1.1.0", "1.2.0", false));
        assertFalse(DevNoticePolicy.shouldShowNotice("1.2.0", "1.2.0", false));
        assertFalse(DevNoticePolicy.shouldShowNotice(" 1.2.0 ", "1.2.0", false));
        assertFalse(DevNoticePolicy.shouldShowNotice("", "1.2.0", true));
        assertFalse(DevNoticePolicy.shouldShowNotice("", "", false));
    }

    @Test
    void runsFullEntranceIdleBreakAndExitChoreography() {
        MainMenuNoticeAnimator animator = new MainMenuNoticeAnimator();
        LayoutBounds layout = MainMenuNoticeLayout.compute(640, 360);

        assertEquals(MainMenuNoticeAnimator.Phase.HIDDEN, animator.getPhase());
        animator.startEntrance(layout);
        assertEquals(MainMenuNoticeAnimator.Phase.RUNNING_IN, animator.getPhase());
        assertTrue(animator.getLeftActor().offsetX > 100.0F);
        assertTrue(layout.leftActorAnchorX() + animator.getLeftActor().offsetX > 640.0F);
        assertTrue(layout.rightActorAnchorX() + animator.getRightActor().offsetX > 640.0F);
        assertEquals(-1, animator.getBreakStage());
        assertFalse(animator.triggerDismiss());

        step(animator, layout, 1.25F);
        assertEquals(MainMenuNoticeAnimator.Phase.PLACING_SIGNS, animator.getPhase());
        assertEquals(0.0F, animator.getLeftActor().offsetX, 1.0E-4F);

        step(animator, layout, 0.70F);
        assertEquals(MainMenuNoticeAnimator.Phase.IDLE, animator.getPhase());
        assertEquals(1.0F, animator.getSignScale(), 1.0E-4F);
        assertTrue(animator.areButtonsInteractive());

        assertTrue(animator.triggerDismiss());
        assertFalse(animator.triggerDismiss());
        assertEquals(MainMenuNoticeAnimator.Phase.BREAKING_SIGNS, animator.getPhase());
        assertFalse(animator.areButtonsInteractive());
        assertEquals(0, animator.getBreakStage());

        step(animator, layout, 0.40F);
        assertFalse(animator.getParticles().isEmpty());
        assertEquals(NoticeSceneSpec.DESTROY_STAGE_COUNT - 1, animator.getBreakStage());

        step(animator, layout, 0.35F);
        assertEquals(MainMenuNoticeAnimator.Phase.RUNNING_OUT, animator.getPhase());
        assertEquals(0.0F, animator.getSignScale(), 1.0E-4F);

        step(animator, layout, 0.50F);
        assertTrue(animator.getLeftActor().offsetX > 10.0F);
        assertTrue(animator.getLeftActor().bodyYawDeg < -50.0F);

        step(animator, layout, 0.75F);
        assertEquals(MainMenuNoticeAnimator.Phase.HIDDEN, animator.getPhase());
        assertTrue(animator.isDismissCompleted());
        assertTrue(animator.getParticles().isEmpty());
    }

    @Test
    void handlesNonFiniteDeltaTimeHideMidBreakAndDegenerateViewports() {
        MainMenuNoticeAnimator animator = new MainMenuNoticeAnimator();
        LayoutBounds tiny = MainMenuNoticeLayout.compute(0, 0);
        assertTrue(tiny.leftSign().width() > 0);
        assertTrue(tiny.closeButton().width() > 0);
        assertTrue(tiny.dontShowButton().width() > 0);

        animator.update(0.1F, tiny);
        assertEquals(MainMenuNoticeAnimator.Phase.HIDDEN, animator.getPhase());

        animator.startEntrance(tiny);
        animator.update(Float.NaN, tiny);
        animator.update(Float.POSITIVE_INFINITY, tiny);
        animator.update(-5.0F, tiny);
        assertTrue(Float.isFinite(animator.getLeftActor().offsetX));
        assertEquals(MainMenuNoticeAnimator.Phase.RUNNING_IN, animator.getPhase());

        step(animator, tiny, 2.0F);
        assertTrue(animator.triggerDismiss());
        step(animator, tiny, 0.40F);
        assertFalse(animator.getParticles().isEmpty());

        animator.hideImmediately();
        assertEquals(MainMenuNoticeAnimator.Phase.HIDDEN, animator.getPhase());
        assertTrue(animator.getParticles().isEmpty());
    }

    @Test
    void layoutStaysWithinViewportAndNeverOverlapsVanillaMainMenuButtons() {
        LayoutBounds small = MainMenuNoticeLayout.compute(320, 240);
        assertTrue(small.leftSign().x() >= 4);
        assertTrue(small.rightSign().x() + small.rightSign().width() <= 320);
        assertTrue(small.closeButton().y() + small.closeButton().height() <= 240 - 14);
        assertTrue(small.dontShowButton().x() >= small.closeButton().x() + small.closeButton().width());

        assertNoVanillaMenuOverlap(480, 270);
        assertNoVanillaMenuOverlap(427, 240);
        assertNoVanillaMenuOverlap(640, 360);
        assertNoVanillaMenuOverlap(960, 540);
        assertNoVanillaMenuOverlap(1920, 1080);
    }

    @Test
    void buttonsNeverOverlapAndFitWidestLabelsAcrossResolutions() {
        int[][] sizes = {{320, 240}, {427, 240}, {480, 270}, {640, 360}, {960, 540}, {1920, 1080}};
        for (int[] size : sizes) {
            LayoutBounds layout = MainMenuNoticeLayout.compute(size[0], size[1]);
            assertFalse(layout.closeButton().intersects(layout.dontShowButton()));
            assertFalse(layout.leftSign().intersects(layout.rightSign()) && !layout.stacked());
            assertTrue(layout.dontShowButton().width() >= 80);
            assertTrue(layout.closeButton().width() >= 44);
            assertFalse(layout.leftSign().intersects(layout.closeButton()));
            assertFalse(layout.rightSign().intersects(layout.dontShowButton()));
            assertTrue(layout.leftEntryOffsetX() > 0.0F);
            assertTrue(layout.rightEntryOffsetX() > 0.0F);
        }
    }

    private static void assertNoVanillaMenuOverlap(int w, int h) {
        LayoutBounds layout = MainMenuNoticeLayout.compute(w, h);
        int j = h / 4 + 48;
        MainMenuNoticeLayout.Rect quitBtn = new MainMenuNoticeLayout.Rect(w / 2 + 2, j + 84, 98, 20);
        MainMenuNoticeLayout.Rect modsBtn = new MainMenuNoticeLayout.Rect(w / 2 - 100, j + 48, 200, 20);
        assertFalse(layout.leftSign().intersects(quitBtn));
        assertFalse(layout.rightSign().intersects(quitBtn));
        assertFalse(layout.closeButton().intersects(quitBtn));
        assertFalse(layout.dontShowButton().intersects(quitBtn));
        assertFalse(layout.leftSign().intersects(modsBtn));
        assertFalse(layout.rightSign().intersects(modsBtn));
        assertTrue(layout.dontShowButton().right() <= w);
        assertTrue(layout.closeButton().bottom() <= h - 14);
    }

    private static void step(MainMenuNoticeAnimator animator, LayoutBounds layout, float totalSeconds) {
        float stepDt = 0.025F;
        int steps = Math.max(1, Math.round(totalSeconds / stepDt));
        for (int i = 0; i < steps; i++) {
            animator.update(stepDt, layout);
        }
    }
}
