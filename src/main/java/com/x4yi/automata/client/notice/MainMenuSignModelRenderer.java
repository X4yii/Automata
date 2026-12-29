package com.x4yi.automata.client.notice;

import java.util.List;

import org.lwjgl.opengl.GL11;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.model.ModelSign;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.client.notice.MainMenuNoticeLayout.Rect;

@SideOnly(Side.CLIENT)
final class MainMenuSignModelRenderer {

    private ModelSign signModel;

    void render(
            Minecraft mc,
            Rect rect,
            float animScale,
            float shakeX,
            float shakeY,
            float yawDeg,
            float stickEndY,
            String title,
            String body,
            int breakStage) {
        if (signModel == null) {
            signModel = new ModelSign();
        }
        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevAlpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        boolean prevLighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        int prevShadeModel = GL11.glGetInteger(GL11.GL_SHADE_MODEL);

        float blockScale = (rect.width() / NoticeSceneSpec.SIGN_BOARD_WIDTH_UNITS) * animScale;
        float availableStickPx = Math.max(0.0F, stickEndY - rect.bottom());
        float fullStickPx = Math.max(1.0F, NoticeSceneSpec.SIGN_STICK_LENGTH_UNITS * blockScale);
        float stickScaleY = MathHelper.clamp(availableStickPx / fullStickPx, 0.0F, 1.0F);

        GlStateManager.pushMatrix();
        try {
            GlStateManager.enableColorMaterial();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.enableAlpha();
            enableUiBlend();
            GlStateManager.enableRescaleNormal();
            GlStateManager.enableCull();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

            RenderHelper.enableGUIStandardItemLighting();
            GlStateManager.translate(rect.centerX() + shakeX, rect.bottom() + shakeY, NoticeSceneSpec.SIGN_DEPTH_Z);
            GlStateManager.scale(blockScale, blockScale, -blockScale);
            GlStateManager.rotate(yawDeg, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(NoticeSceneSpec.SIGN_PITCH_DEG, 1.0F, 0.0F, 0.0F);
            GlStateManager.translate(0.0F, -NoticeSceneSpec.SIGN_BOARD_BOTTOM_Y, 0.0F);

            mc.getTextureManager().bindTexture(NoticeSceneSpec.SIGN_TEXTURE);
            signModel.signBoard.render(NoticeSceneSpec.MODEL_UNIT);
            if (stickScaleY > 0.03F) {
                GlStateManager.pushMatrix();
                GlStateManager.translate(0.0F, NoticeSceneSpec.SIGN_BOARD_BOTTOM_Y, 0.0F);
                GlStateManager.scale(1.0F, stickScaleY, 1.0F);
                GlStateManager.translate(0.0F, -NoticeSceneSpec.SIGN_BOARD_BOTTOM_Y, 0.0F);
                signModel.signStick.render(NoticeSceneSpec.MODEL_UNIT);
                GlStateManager.popMatrix();
            }

            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            if (breakStage >= 0 && breakStage < NoticeSceneSpec.DESTROY_STAGE_COUNT) {
                renderCracks(mc, breakStage);
            }
            GlStateManager.depthMask(false);
            enableUiBlend();

            GlStateManager.translate(0.0F, -0.50F, -0.072F);
            TextFit fit = computeTextFit(mc.fontRenderer, title, body);
            GlStateManager.scale(fit.textUnit, fit.textUnit, fit.textUnit);
            drawSignText(mc.fontRenderer, fit);
        } finally {
            GlStateManager.depthMask(prevDepthMask);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.shadeModel(prevShadeModel);
            if (prevLighting) {
                GlStateManager.enableLighting();
            } else {
                GlStateManager.disableLighting();
            }
            GlStateManager.disableRescaleNormal();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            if (!prevAlpha) {
                GlStateManager.disableAlpha();
            }
            if (prevCull) {
                GlStateManager.enableCull();
            } else {
                GlStateManager.disableCull();
            }
            if (prevBlend) {
                enableUiBlend();
            } else {
                GlStateManager.disableBlend();
            }
            if (!prevDepth) {
                GlStateManager.disableDepth();
            }
            GlStateManager.popMatrix();
        }
    }

    private static void renderCracks(Minecraft mc, int stage) {
        mc.getTextureManager().bindTexture(NoticeSceneSpec.DESTROY_STAGE_TEXTURES[stage]);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.DST_COLOR,
                GlStateManager.DestFactor.SRC_COLOR,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO);
        GlStateManager.color(1.0F, 1.0F, 1.0F, NoticeSceneSpec.CRACK_ALPHA);
        GlStateManager.doPolygonOffset(NoticeSceneSpec.CRACK_POLYGON_OFFSET, NoticeSceneSpec.CRACK_POLYGON_OFFSET);
        GlStateManager.enablePolygonOffset();
        try {
            Tessellator tessellator = Tessellator.getInstance();
            BufferBuilder buffer = tessellator.getBuffer();
            float hw = NoticeSceneSpec.SIGN_BOARD_HALF_WIDTH;
            float top = NoticeSceneSpec.SIGN_BOARD_TOP_Y;
            float bottom = NoticeSceneSpec.SIGN_BOARD_BOTTOM_Y;
            float z = NoticeSceneSpec.SIGN_BOARD_FRONT_Z;
            buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
            buffer.pos(-hw, top, z).tex(0.0D, 0.0D).endVertex();
            buffer.pos(-hw, bottom, z).tex(0.0D, 1.0D).endVertex();
            buffer.pos(hw, bottom, z).tex(1.0D, 1.0D).endVertex();
            buffer.pos(hw, top, z).tex(1.0D, 0.0D).endVertex();
            tessellator.draw();
        } finally {
            GlStateManager.disablePolygonOffset();
            GlStateManager.doPolygonOffset(0.0F, 0.0F);
            enableUiBlend();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private record TextFit(float textUnit, List<String> titleLines, List<String> bodyLines, int totalHeight) {}

    private static TextFit computeTextFit(FontRenderer font, String title, String body) {
        int lineStep = font.FONT_HEIGHT + NoticeSceneSpec.SIGN_TEXT_LINE_GAP;
        TextFit fallback = null;
        for (float unit = NoticeSceneSpec.SIGN_TEXT_UNIT_MAX;
                unit >= NoticeSceneSpec.SIGN_TEXT_UNIT_MIN - 0.00001F;
                unit -= NoticeSceneSpec.SIGN_TEXT_UNIT_STEP) {
            float clampedUnit = Math.max(NoticeSceneSpec.SIGN_TEXT_UNIT_MIN, unit);
            int maxWidth = Math.max(
                    NoticeSceneSpec.SIGN_TEXT_MIN_WRAP_WIDTH,
                    (int) (NoticeSceneSpec.SIGN_BOARD_INNER_WIDTH / clampedUnit));
            float maxHeight = NoticeSceneSpec.SIGN_BOARD_INNER_HEIGHT / clampedUnit;
            List<String> titleLines = font.listFormattedStringToWidth(title, maxWidth);
            List<String> bodyLines = font.listFormattedStringToWidth(body, maxWidth);
            int totalLines = titleLines.size() + bodyLines.size();
            int sectionGap = (!titleLines.isEmpty() && !bodyLines.isEmpty())
                    ? NoticeSceneSpec.SIGN_TEXT_SECTION_GAP
                    : 0;
            int totalHeight = totalLines > 0
                    ? totalLines * lineStep - NoticeSceneSpec.SIGN_TEXT_LINE_GAP + sectionGap
                    : 0;
            TextFit candidate = new TextFit(clampedUnit, titleLines, bodyLines, totalHeight);
            fallback = candidate;
            if (totalHeight <= maxHeight && linesFitWidth(font, titleLines, maxWidth) && linesFitWidth(font, bodyLines, maxWidth)) {
                return candidate;
            }
        }
        return fallback;
    }

    private static boolean linesFitWidth(FontRenderer font, List<String> lines, int maxWidth) {
        for (String line : lines) {
            if (font.getStringWidth(line) > maxWidth) {
                return false;
            }
        }
        return true;
    }

    private static void drawSignText(FontRenderer font, TextFit fit) {
        int lineStep = font.FONT_HEIGHT + NoticeSceneSpec.SIGN_TEXT_LINE_GAP;
        int curY = -fit.totalHeight / 2;
        for (String line : fit.titleLines) {
            font.drawString(line, -font.getStringWidth(line) / 2, curY, NoticeSceneSpec.SIGN_TITLE_COLOR);
            curY += lineStep;
        }
        if (!fit.titleLines.isEmpty() && !fit.bodyLines.isEmpty()) {
            curY += NoticeSceneSpec.SIGN_TEXT_SECTION_GAP;
        }
        for (String line : fit.bodyLines) {
            font.drawString(line, -font.getStringWidth(line) / 2, curY, NoticeSceneSpec.SIGN_TEXT_COLOR);
            curY += lineStep;
        }
    }

    static void enableUiBlend() {
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO);
    }
}
