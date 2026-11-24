package com.x4yi.automata.client.notice;

import java.util.List;

import org.lwjgl.opengl.GL11;

import com.x4yi.x4ui.api.client.gui.IGraphics;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.ActorPose;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.LayoutBounds;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.Rect;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.WoodParticle;

@SideOnly(Side.CLIENT)
public final class MainMenuNoticeRenderer {

    private final MainMenuSignModelRenderer signRenderer = new MainMenuSignModelRenderer();
    private ModelPlayer steveModel;
    private ModelPlayer alexModel;

    private void ensureModels() {
        if (steveModel == null) {
            steveModel = new ModelPlayer(0.0F, false);
        }
        if (alexModel == null) {
            alexModel = new ModelPlayer(0.0F, true);
        }
    }

    public void render(
            IGraphics gfx,
            MainMenuNoticeAnimator animator,
            LayoutBounds layout,
            int screenWidth,
            int screenHeight,
            int mouseX,
            int mouseY) {
        if (!animator.isVisible()) {
            return;
        }
        ensureModels();

        int clipX = Math.max(0, layout.stage().x() - 4);
        int clipY = Math.max(0, layout.stage().y() - 4);
        int clipW = Math.max(1, screenWidth - clipX);
        int clipBottom = Math.min(screenHeight, Math.round(layout.actorFeetY()) + NoticeSceneSpec.CLIP_FEET_PADDING);
        int clipH = Math.max(1, clipBottom - clipY);

        gfx.pushClip(clipX, clipY, clipW, clipH);
        try {
            gfx.clearDepthBuffer();
            gfx.renderCustom(mc -> {
                if (mc == null || mc.fontRenderer == null) {
                    return;
                }
                renderActor(mc, steveModel, NoticeSceneSpec.STEVE_SKIN, animator.getLeftActor(),
                        layout.leftActorAnchorX(), layout.actorFeetY(), NoticeSceneSpec.LEFT_ACTOR_DEPTH_Z,
                        mouseX, mouseY, animator.getPhase());
                renderActor(mc, alexModel, NoticeSceneSpec.ALEX_SKIN, animator.getRightActor(),
                        layout.rightActorAnchorX(), layout.actorFeetY(), NoticeSceneSpec.RIGHT_ACTOR_DEPTH_Z,
                        mouseX, mouseY, animator.getPhase());

                float signScale = animator.getSignScale();
                if (signScale > 0.02F) {
                    String leftTitle = I18n.format("gui.automata.dev_notice.sign_left.title", AutomataMod.VERSION);
                    String leftBody = I18n.format("gui.automata.dev_notice.sign_left.body");
                    String rightTitle = I18n.format("gui.automata.dev_notice.sign_right.title");
                    String rightBody = I18n.format("gui.automata.dev_notice.sign_right.body");
                    float leftStickEnd = layout.stacked() ? layout.rightSign().y() : layout.actorFeetY();
                    float rightStickEnd = layout.actorFeetY();
                    float yaw = layout.stacked()
                            ? NoticeSceneSpec.SIGN_YAW_STACKED
                            : NoticeSceneSpec.SIGN_YAW_HORIZONTAL;
                    int breakStage = animator.getBreakStage();
                    signRenderer.render(mc, layout.leftSign(), signScale,
                            animator.getSignShakeX(), animator.getSignShakeY(),
                            -yaw, leftStickEnd, leftTitle, leftBody, breakStage);
                    signRenderer.render(mc, layout.rightSign(), signScale,
                            -animator.getSignShakeX(), animator.getSignShakeY(),
                            yaw, rightStickEnd, rightTitle, rightBody, breakStage);
                }
            });
        } finally {
            gfx.popClip();
        }

        renderParticles(gfx, animator.getParticles());
    }

    private void renderActor(
            Minecraft mc,
            ModelPlayer model,
            ResourceLocation texture,
            ActorPose pose,
            float anchorX,
            float feetY,
            float depthZ,
            int mouseX,
            int mouseY,
            MainMenuNoticeAnimator.Phase phase) {
        float drawX = anchorX + pose.offsetX;
        float drawY = feetY + pose.offsetY;
        float headYawRad = 0.0F;
        float headPitchRad = 0.0F;
        if (phase == MainMenuNoticeAnimator.Phase.IDLE) {
            float relX = MathHelper.clamp((mouseX - drawX) / 90.0F, -1.0F, 1.0F);
            float relY = MathHelper.clamp((mouseY - (drawY - pose.scale * 1.65F)) / 90.0F, -1.0F, 1.0F);
            headYawRad = -relX * 0.42F;
            headPitchRad = relY * 0.25F;
        }
        poseBipedLimbs(model, pose, headYawRad, headPitchRad);

        boolean prevDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean prevCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean prevAlpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        boolean prevLighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        int prevShadeModel = GL11.glGetInteger(GL11.GL_SHADE_MODEL);

        GlStateManager.pushMatrix();
        try {
            GlStateManager.enableColorMaterial();
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.enableAlpha();
            MainMenuSignModelRenderer.enableUiBlend();
            GlStateManager.enableRescaleNormal();
            GlStateManager.enableCull();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

            RenderHelper.enableGUIStandardItemLighting();
            GlStateManager.translate(drawX, drawY, depthZ);
            GlStateManager.scale(pose.scale, pose.scale, -pose.scale);
            GlStateManager.translate(0.0F, -1.5F, 0.0F);
            GlStateManager.rotate(pose.bodyYawDeg, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(NoticeSceneSpec.ACTOR_BASE_TILT_DEG + pose.bodyPitchDeg, 1.0F, 0.0F, 0.0F);

            mc.getTextureManager().bindTexture(texture);
            float unit = NoticeSceneSpec.MODEL_UNIT;
            model.bipedHead.render(unit);
            model.bipedHeadwear.render(unit);
            model.bipedBody.render(unit);
            model.bipedBodyWear.render(unit);
            model.bipedRightArm.render(unit);
            model.bipedRightArmwear.render(unit);
            model.bipedLeftArm.render(unit);
            model.bipedLeftArmwear.render(unit);
            model.bipedRightLeg.render(unit);
            model.bipedRightLegwear.render(unit);
            model.bipedLeftLeg.render(unit);
            model.bipedLeftLegwear.render(unit);
        } finally {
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
            if (!prevCull) {
                GlStateManager.disableCull();
            }
            if (prevBlend) {
                MainMenuSignModelRenderer.enableUiBlend();
            } else {
                GlStateManager.disableBlend();
            }
            if (!prevDepth) {
                GlStateManager.disableDepth();
            }
            GlStateManager.popMatrix();
        }
    }

    private static void poseBipedLimbs(
            ModelPlayer model,
            ActorPose pose,
            float headYawRad,
            float headPitchRad) {
        model.bipedHead.rotateAngleY = headYawRad;
        model.bipedHead.rotateAngleX = headPitchRad;
        model.bipedHead.rotateAngleZ = 0.0F;
        model.bipedBody.rotateAngleX = 0.0F;
        model.bipedBody.rotateAngleY = 0.0F;
        model.bipedBody.rotateAngleZ = 0.0F;

        float legSwing = MathHelper.cos(pose.limbPhase) * 1.15F * pose.limbAmount;
        float armWalk = MathHelper.cos(pose.limbPhase + (float) Math.PI) * 0.95F * pose.limbAmount;
        float breath = MathHelper.sin(pose.breathPhase) * 0.045F;

        model.bipedRightLeg.rotateAngleX = legSwing;
        model.bipedRightLeg.rotateAngleY = 0.0F;
        model.bipedRightLeg.rotateAngleZ = 0.0F;
        model.bipedLeftLeg.rotateAngleX = -legSwing;
        model.bipedLeftLeg.rotateAngleY = 0.0F;
        model.bipedLeftLeg.rotateAngleZ = 0.0F;

        float actionArmX = armWalk - pose.armSwing * 1.45F;
        float actionArmY = -pose.armSwing * 0.32F;
        float idleArmX = -armWalk - pose.armSwing * 0.25F;

        if (pose.mirrorArm) {
            model.bipedLeftArm.rotateAngleX = -armWalk - pose.armSwing * 1.45F;
            model.bipedLeftArm.rotateAngleY = pose.armSwing * 0.32F;
            model.bipedLeftArm.rotateAngleZ = -0.06F - breath;
            model.bipedRightArm.rotateAngleX = armWalk - pose.armSwing * 0.25F;
            model.bipedRightArm.rotateAngleY = 0.0F;
            model.bipedRightArm.rotateAngleZ = 0.06F + breath;
        } else {
            model.bipedRightArm.rotateAngleX = actionArmX;
            model.bipedRightArm.rotateAngleY = actionArmY;
            model.bipedRightArm.rotateAngleZ = 0.06F + breath;
            model.bipedLeftArm.rotateAngleX = idleArmX;
            model.bipedLeftArm.rotateAngleY = 0.0F;
            model.bipedLeftArm.rotateAngleZ = -0.06F - breath;
        }

        ModelBase.copyModelAngles(model.bipedHead, model.bipedHeadwear);
        ModelBase.copyModelAngles(model.bipedBody, model.bipedBodyWear);
        ModelBase.copyModelAngles(model.bipedRightArm, model.bipedRightArmwear);
        ModelBase.copyModelAngles(model.bipedLeftArm, model.bipedLeftArmwear);
        ModelBase.copyModelAngles(model.bipedRightLeg, model.bipedRightLegwear);
        ModelBase.copyModelAngles(model.bipedLeftLeg, model.bipedLeftLegwear);
    }

    private static void renderParticles(IGraphics gfx, List<WoodParticle> particles) {
        for (WoodParticle p : particles) {
            float alpha = MathHelper.clamp(1.0F - (p.age / Math.max(0.01F, p.maxLife)), 0.0F, 1.0F);
            int color = (((int) (alpha * 255.0F) & 0xFF) << 24) | (p.color & 0x00FFFFFF);
            int size = Math.max(2, Math.round(p.size));
            int half = size / 2;
            gfx.drawRect(Math.round(p.x) - half, Math.round(p.y) - half, size, size, color);
        }
    }
}
