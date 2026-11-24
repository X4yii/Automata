package com.x4yi.automata.client.notice;

import javax.annotation.Nullable;

public final class MainMenuNoticeLayout {

    public record Rect(int x, int y, int width, int height) {
        public boolean contains(int mx, int my) {
            return mx >= x && mx < x + width && my >= y && my < y + height;
        }

        public int centerX() {
            return x + width / 2;
        }

        public int right() {
            return x + width;
        }

        public int bottom() {
            return y + height;
        }

        public boolean intersects(Rect other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }

    public record LayoutBounds(
            Rect stage,
            Rect leftSign,
            Rect rightSign,
            Rect closeButton,
            Rect dontShowButton,
            float leftActorAnchorX,
            float rightActorAnchorX,
            float actorFeetY,
            float actorBaseScale,
            float leftEntryOffsetX,
            float rightEntryOffsetX,
            boolean stacked,
            boolean fitsViewport) {}

    public static final class ActorPose {
        public float offsetX;
        public float offsetY;
        public float scale = NoticeSceneSpec.DEFAULT_ACTOR_SCALE;
        public float bodyYawDeg;
        public float bodyPitchDeg;
        public float limbPhase;
        public float limbAmount;
        public float armSwing;
        public float breathPhase;
        public boolean mirrorArm;
    }

    public static final class WoodParticle {
        public float x;
        public float y;
        public float vx;
        public float vy;
        public float size;
        public int color;
        public float age;
        public float maxLife;

        public WoodParticle(float x, float y, float vx, float vy, float size, int color, float maxLife) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.size = size;
            this.color = color;
            this.maxLife = maxLife;
        }
    }

    private record ButtonRects(Rect close, Rect dontShow, int topY) {}

    private MainMenuNoticeLayout() {}

    public static LayoutBounds compute(int screenWidth, int screenHeight) {
        int safeW = Math.max(220, screenWidth);
        int defaultMenuRight = safeW / 2 + NoticeSceneSpec.CENTER_MENU_HALF_WIDTH;
        return compute(screenWidth, screenHeight, defaultMenuRight);
    }

    public static LayoutBounds compute(int screenWidth, int screenHeight, int reservedCenterRightX) {
        int safeW = Math.max(220, screenWidth);
        int safeH = Math.max(150, screenHeight);
        int clampedReserved = reservedCenterRightX >= safeW ? safeW : reservedCenterRightX + 4;
        int gutterLeft = Math.min(safeW - 80, Math.max(4, clampedReserved));
        int gutterRight = safeW - NoticeSceneSpec.MARGIN_RIGHT;
        int gutterWidth = gutterRight - gutterLeft;
        int buttonY = Math.max(82, safeH - NoticeSceneSpec.MARGIN_BOTTOM - NoticeSceneSpec.BUTTON_HEIGHT);
        boolean fits = screenWidth >= NoticeSceneSpec.MIN_VIEWPORT_WIDTH
                && screenHeight >= NoticeSceneSpec.MIN_VIEWPORT_HEIGHT
                && gutterWidth >= NoticeSceneSpec.RIGHT_GUTTER_STACKED_MIN;

        LayoutBounds horizontal = computeHorizontal(safeW, gutterLeft, gutterRight, buttonY, fits);
        if (horizontal != null) {
            return horizontal;
        }
        if (gutterWidth >= NoticeSceneSpec.RIGHT_GUTTER_STACKED_MIN) {
            return computeStacked(safeW, gutterLeft, gutterRight, buttonY, fits);
        }
        return computeCompactFallback(safeW, buttonY, false);
    }

    private static ButtonRects buttons(int x, int width, int bottomRowY) {
        int h = NoticeSceneSpec.BUTTON_HEIGHT;
        int gap = NoticeSceneSpec.BUTTON_GAP;
        int safeWidth = Math.max(1, width);
        if (safeWidth >= NoticeSceneSpec.MIN_HORIZONTAL_BUTTONS_WIDTH) {
            int closeW = Math.max(
                    NoticeSceneSpec.MIN_CLOSE_BUTTON_WIDTH,
                    (int) (safeWidth * NoticeSceneSpec.CLOSE_BUTTON_WIDTH_RATIO));
            int dontW = Math.max(1, safeWidth - closeW - gap);
            return new ButtonRects(
                    new Rect(x, bottomRowY, closeW, h),
                    new Rect(x + closeW + gap, bottomRowY, dontW, h),
                    bottomRowY);
        }
        int closeY = bottomRowY - h - gap;
        return new ButtonRects(new Rect(x, closeY, safeWidth, h), new Rect(x, bottomRowY, safeWidth, h), closeY);
    }

    @Nullable
    private static LayoutBounds computeHorizontal(int safeW, int gutterLeft, int gutterRight, int buttonY, boolean fits) {
        int gutterWidth = gutterRight - gutterLeft;
        float scale = Math.max(
                NoticeSceneSpec.MIN_ACTOR_SCALE,
                Math.min(NoticeSceneSpec.DEFAULT_ACTOR_SCALE, gutterWidth / NoticeSceneSpec.GUTTER_TO_ACTOR_SCALE_DIVISOR));
        float half = scale * NoticeSceneSpec.ACTOR_HALF_WIDTH_RATIO + NoticeSceneSpec.ACTOR_HALF_WIDTH_PADDING;
        float clearance = scale * NoticeSceneSpec.ACTOR_CLEARANCE_RATIO + NoticeSceneSpec.ACTOR_CLEARANCE_PADDING;
        int signsTotalW = Math.min(
                NoticeSceneSpec.MAX_SIGNS_TOTAL_WIDTH,
                Math.round(gutterWidth - 2.0F * (half + clearance)));
        if (signsTotalW < NoticeSceneSpec.MIN_SIGNS_TOTAL_WIDTH) {
            return null;
        }
        float rightActorX = gutterRight - half;
        int signsRight = Math.round(rightActorX - clearance);
        int signsLeft = signsRight - signsTotalW;
        float leftActorX = signsLeft - clearance;

        ButtonRects btn = buttons(signsLeft, signsTotalW, buttonY);
        int signGap = NoticeSceneSpec.SIGN_GAP;
        int signW = (signsTotalW - signGap) / 2;
        int signH = Math.max(34, Math.round(signW * 0.50F));
        int signY = Math.max(20, btn.topY() - signH - 12);
        Rect leftSign = new Rect(signsLeft, signY, signW, signH);
        Rect rightSign = new Rect(signsLeft + signW + signGap, signY, signsTotalW - signW - signGap, signH);
        return assemble(safeW, leftSign, rightSign, btn, leftActorX, rightActorX, scale, false, fits);
    }

    private static LayoutBounds computeStacked(int safeW, int gutterLeft, int gutterRight, int buttonY, boolean fits) {
        int gutterWidth = gutterRight - gutterLeft;
        int btnAreaW = Math.max(88, gutterWidth - 2);
        int btnStartX = gutterLeft + (gutterWidth - btnAreaW) / 2;
        ButtonRects btn = buttons(btnStartX, btnAreaW, buttonY);

        int actorMargin = gutterWidth >= 120 ? 16 : 12;
        int signW = Math.min(92, Math.max(66, gutterWidth - actorMargin * 2));
        int maxSignH = Math.max(20, (btn.topY() - 18 - NoticeSceneSpec.SIGN_GAP) / 2);
        int signH = Math.min(maxSignH, Math.max(32, Math.round(signW * 0.48F)));
        int signX = gutterLeft + (gutterWidth - signW) / 2;
        int bottomSignY = Math.max(12 + signH + NoticeSceneSpec.SIGN_GAP, btn.topY() - signH - 10);
        if (bottomSignY + signH > btn.topY() - 2) {
            bottomSignY = Math.max(12, btn.topY() - signH - 2);
        }
        int topSignY = Math.max(6, bottomSignY - signH - NoticeSceneSpec.SIGN_GAP);
        Rect leftSign = new Rect(signX, topSignY, signW, signH);
        Rect rightSign = new Rect(signX, bottomSignY, signW, signH);

        float scale = gutterWidth >= 120 ? 18.0F : NoticeSceneSpec.MIN_ACTOR_SCALE;
        float leftActorX = Math.max(gutterLeft + 6.0F, signX - actorMargin * 0.45F);
        float rightActorX = Math.min(gutterRight - 6.0F, signX + signW + actorMargin * 0.45F);
        return assemble(safeW, leftSign, rightSign, btn, leftActorX, rightActorX, scale, true, fits);
    }

    private static LayoutBounds computeCompactFallback(int safeW, int buttonY, boolean fits) {
        int marginRight = NoticeSceneSpec.MARGIN_RIGHT;
        int actorMargin = 16;
        int signsTotalW = Math.max(120, Math.min(168, safeW - marginRight - actorMargin * 2 - 8));
        int signsRight = safeW - marginRight - actorMargin;
        int signsLeft = Math.max(4, signsRight - signsTotalW);
        signsTotalW = Math.max(112, signsRight - signsLeft);

        ButtonRects btn = buttons(signsLeft, signsTotalW, buttonY);
        int signGap = NoticeSceneSpec.SIGN_GAP;
        int signW = (signsTotalW - signGap) / 2;
        int signH = Math.max(30, Math.round(signW * 0.50F));
        int signY = Math.max(18, btn.topY() - signH - 10);
        Rect leftSign = new Rect(signsLeft, signY, signW, signH);
        Rect rightSign = new Rect(signsLeft + signW + signGap, signY, signsTotalW - signW - signGap, signH);

        float leftActorX = Math.max(10.0F, signsLeft - actorMargin * 0.5F);
        float rightActorX = Math.min(safeW - 10.0F, signsRight + actorMargin * 0.5F);
        return assemble(safeW, leftSign, rightSign, btn, leftActorX, rightActorX, NoticeSceneSpec.MIN_ACTOR_SCALE, false, fits);
    }

    private static LayoutBounds assemble(
            int safeW,
            Rect leftSign,
            Rect rightSign,
            ButtonRects btn,
            float leftActorX,
            float rightActorX,
            float scale,
            boolean stacked,
            boolean fits) {
        float actorFeetY = btn.topY() - 3.0F;
        int stageLeft = Math.max(0, Math.round(leftActorX - scale * 0.65F));
        int stageRight = Math.min(safeW, Math.round(rightActorX + scale * 0.65F));
        int signTop = Math.min(leftSign.y(), rightSign.y());
        int stageTop = Math.max(0, Math.min(signTop - 6, Math.round(actorFeetY - scale * 2.2F)));
        Rect stage = new Rect(stageLeft, stageTop, Math.max(1, stageRight - stageLeft), Math.max(1, btn.topY() - stageTop));
        float entryMargin = scale * NoticeSceneSpec.ENTRY_OFFSCREEN_MARGIN_RATIO;
        return new LayoutBounds(
                stage, leftSign, rightSign, btn.close(), btn.dontShow(),
                leftActorX, rightActorX, actorFeetY, scale,
                safeW + entryMargin - leftActorX, safeW + entryMargin - rightActorX, stacked, fits);
    }
}
