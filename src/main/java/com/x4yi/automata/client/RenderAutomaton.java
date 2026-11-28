package com.x4yi.automata.client;

import javax.annotation.Nullable;

import org.lwjgl.opengl.GL11;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.entity.RenderBiped;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.entity.layers.LayerBipedArmor;
import net.minecraft.client.renderer.entity.layers.LayerHeldItem;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Items;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumHandSide;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.compat.AquaAcrobaticsCompat;
import com.x4yi.automata.compat.WingsCompat;
import com.x4yi.automata.entity.EntityAutomaton;

@SideOnly(Side.CLIENT)
public class RenderAutomaton extends RenderBiped<EntityAutomaton> {

    private static final float PLAYER_RENDER_SCALE = 0.9375F;
    private static final ItemStack DISPLAY_PICKAXE = new ItemStack(Items.DIAMOND_PICKAXE);
    private static final ItemStack DISPLAY_AXE = new ItemStack(Items.DIAMOND_AXE);
    private static final ItemStack DISPLAY_SHOVEL = new ItemStack(Items.DIAMOND_SHOVEL);
    private static final ItemStack DISPLAY_HOE = new ItemStack(Items.DIAMOND_HOE);
    private static final ItemStack DISPLAY_SWORD = new ItemStack(Items.DIAMOND_SWORD);

    private static volatile boolean guiPreviewRender = false;

    public static void setGuiPreviewRender(boolean active) {
        guiPreviewRender = active;
    }

    static boolean isGuiPreviewRender() {
        return guiPreviewRender;
    }

    static float computeEffectiveSwimAnim(EntityAutomaton bot, float partialTicks) {
        if (guiPreviewRender || bot.isDowned() || bot.isRiding()) {
            return 0.0F;
        }
        float wingAmt = bot.getWingFlyingAmount(partialTicks);
        if (wingAmt > 0.0F && !bot.isInWater()) {
            return 0.0F;
        }
        return bot.getSwimAnimation(partialTicks);
    }

    private static final class AutomatonModelPlayer extends ModelPlayer {

        private float activeSwimAnimation;

        private AutomatonModelPlayer(float modelSize, boolean smallArmsIn) {
            super(modelSize, smallArmsIn);
        }

        private void setActiveSwimAnimation(float swimAnimation) {
            this.activeSwimAnimation = swimAnimation;
        }

        @Override
        public void setRotationAngles(
                float limbSwing,
                float limbSwingAmount,
                float ageInTicks,
                float netHeadYaw,
                float headPitch,
                float scaleFactor,
                Entity entityIn) {
            super.setRotationAngles(limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch, scaleFactor, entityIn);
            if (!guiPreviewRender && activeSwimAnimation > 0.0F && AquaAcrobaticsCompat.isLoaded()) {
                this.bipedHead.rotateAngleX = AquaAcrobaticsCompat.lerpSwimHeadPitchRad(
                        activeSwimAnimation, this.bipedHead.rotateAngleX);
                copyModelAngles(this.bipedHead, this.bipedHeadwear);
            }
        }
    }

    private static final class AutomatonArmorBiped extends ModelBiped {

        private float activeSwimAnimation;

        private AutomatonArmorBiped(float modelSize) {
            super(modelSize);
        }

        private void setActiveSwimAnimation(float swimAnimation) {
            this.activeSwimAnimation = swimAnimation;
        }

        @Override
        public void setRotationAngles(
                float limbSwing,
                float limbSwingAmount,
                float ageInTicks,
                float netHeadYaw,
                float headPitch,
                float scaleFactor,
                Entity entityIn) {
            super.setRotationAngles(limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch, scaleFactor, entityIn);
            if (!guiPreviewRender && activeSwimAnimation > 0.0F && AquaAcrobaticsCompat.isLoaded()) {
                this.bipedHead.rotateAngleX = AquaAcrobaticsCompat.lerpSwimHeadPitchRad(
                        activeSwimAnimation, this.bipedHead.rotateAngleX);
                copyModelAngles(this.bipedHead, this.bipedHeadwear);
            }
        }
    }

    private static final class AutomatonArmorLayer extends LayerBipedArmor {

        private float currentRenderSwimAnim;

        private AutomatonArmorLayer(RenderAutomaton renderer) {
            super(renderer);
        }

        @Override
        protected void initArmor() {
            this.modelLeggings = new AutomatonArmorBiped(0.5F);
            this.modelArmor = new AutomatonArmorBiped(1.0F);
        }

        @Override
        public void doRenderLayer(
                EntityLivingBase entitylivingbaseIn,
                float limbSwing,
                float limbSwingAmount,
                float partialTicks,
                float ageInTicks,
                float netHeadYaw,
                float headPitch,
                float scale) {
            currentRenderSwimAnim = entitylivingbaseIn instanceof EntityAutomaton bot
                    ? computeEffectiveSwimAnim(bot, partialTicks)
                    : 0.0F;
            syncArmorModelSwim(this.modelArmor, currentRenderSwimAnim);
            syncArmorModelSwim(this.modelLeggings, currentRenderSwimAnim);
            super.doRenderLayer(
                    entitylivingbaseIn, limbSwing, limbSwingAmount, partialTicks, ageInTicks, netHeadYaw, headPitch, scale);
            currentRenderSwimAnim = 0.0F;
        }

        @Override
        protected ModelBiped getArmorModelHook(
                EntityLivingBase entity,
                ItemStack itemStack,
                EntityEquipmentSlot slot,
                ModelBiped model) {
            ModelBiped resolved = super.getArmorModelHook(entity, itemStack, slot, model);
            syncArmorModelSwim(resolved, currentRenderSwimAnim);
            return resolved;
        }

        private static void syncArmorModelSwim(@Nullable ModelBiped model, float swimAnim) {
            if (model == null) {
                return;
            }
            if (model instanceof AutomatonArmorBiped armorBiped) {
                armorBiped.setActiveSwimAnimation(swimAnim);
            }
            AquaAcrobaticsCompat.applyModelSwimAnimation(model, swimAnim);
        }
    }

    private final AutomatonModelPlayer steveModel;
    private final AutomatonModelPlayer alexModel;

    public RenderAutomaton(RenderManager renderManager) {
        this(renderManager, new AutomatonModelPlayer(0.0F, false));
    }

    private RenderAutomaton(RenderManager renderManager, AutomatonModelPlayer steve) {
        super(renderManager, steve, 0.5F);
        this.steveModel = steve;
        this.alexModel = new AutomatonModelPlayer(0.0F, true);
        addLayer(new AutomatonArmorLayer(this));
        addLayer(new LayerHeldItem(this));
        if (WingsCompat.isLoaded()) {
            addLayer(new LayerAutomatonWings(this));
        }
    }

    @Override
    public void doRender(EntityAutomaton entity, double x, double y, double z, float entityYaw, float partialTicks) {
        AutomatonModelPlayer model = entity.isSlimModel() ? alexModel : steveModel;
        this.mainModel = model;
        setModelVisibilities(entity, model);
        float swimAnim = computeEffectiveSwimAnim(entity, partialTicks);
        if (guiPreviewRender) {
            model.isSneak = false;
        }
        model.setActiveSwimAnimation(swimAnim);
        AquaAcrobaticsCompat.applyModelSwimAnimation(model, swimAnim);
        double renderY = (!guiPreviewRender && entity.isSneaking()) ? y - 0.125D : y;
        super.doRender(entity, x, renderY, z, entityYaw, partialTicks);
        if (!guiPreviewRender && entity.getNeededTool() != EntityAutomaton.NEEDED_TOOL_NONE) {
            renderNeededToolIndicator(entity, x, renderY, z, partialTicks);
        }
    }

    @Override
    protected boolean canRenderName(EntityAutomaton entity) {
        return !guiPreviewRender && super.canRenderName(entity);
    }

    @Override
    public void setLightmap(EntityAutomaton entityLivingIn) {
        if (guiPreviewRender) {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
            return;
        }
        super.setLightmap(entityLivingIn);
    }

    private void renderNeededToolIndicator(EntityAutomaton entity, double x, double y, double z, float partialTicks) {
        ItemStack toolStack = pickDisplayToolStack(entity.getNeededTool());
        if (toolStack.isEmpty()) {
            return;
        }
        boolean prevLighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        double bob = Math.sin((entity.ticksExisted + partialTicks) * 0.15D) * 0.05D;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y + entity.height + 0.65D + bob, z);
            GlStateManager.rotate(-this.renderManager.playerViewY, 0.0F, 1.0F, 0.0F);
            GlStateManager.rotate(this.renderManager.playerViewX, 1.0F, 0.0F, 0.0F);

            GlStateManager.pushMatrix();
            GlStateManager.translate(-0.14F, 0.0F, 0.0F);
            GlStateManager.scale(0.45F, 0.45F, 0.45F);
            GlStateManager.enableRescaleNormal();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            RenderHelper.enableStandardItemLighting();
            Minecraft.getMinecraft().getRenderItem().renderItem(toolStack, ItemCameraTransforms.TransformType.FIXED);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableRescaleNormal();
            GlStateManager.popMatrix();

            FontRenderer font = getFontRendererFromRenderManager();
            GlStateManager.pushMatrix();
            GlStateManager.translate(0.14F, 0.14F, 0.0F);
            GlStateManager.scale(-0.025F, -0.025F, 0.025F);
            GlStateManager.disableLighting();
            font.drawStringWithShadow("?", -font.getStringWidth("?") / 2.0F, -4.0F, 0xFFFF55);
            GlStateManager.popMatrix();
        } finally {
            if (prevLighting) {
                GlStateManager.enableLighting();
            } else {
                GlStateManager.disableLighting();
            }
            GlStateManager.popMatrix();
        }
    }

    private static ItemStack pickDisplayToolStack(byte toolType) {
        return switch (toolType) {
            case EntityAutomaton.NEEDED_TOOL_PICKAXE -> DISPLAY_PICKAXE;
            case EntityAutomaton.NEEDED_TOOL_AXE -> DISPLAY_AXE;
            case EntityAutomaton.NEEDED_TOOL_SHOVEL -> DISPLAY_SHOVEL;
            case EntityAutomaton.NEEDED_TOOL_HOE -> DISPLAY_HOE;
            case EntityAutomaton.NEEDED_TOOL_SWORD -> DISPLAY_SWORD;
            default -> ItemStack.EMPTY;
        };
    }

    @Override
    protected void preRenderCallback(EntityAutomaton entitylivingbaseIn, float partialTickTime) {
        GlStateManager.scale(PLAYER_RENDER_SCALE, PLAYER_RENDER_SCALE, PLAYER_RENDER_SCALE);
    }

    private static void setModelVisibilities(EntityAutomaton entity, ModelPlayer model) {
        model.setVisible(true);
        model.isSneak = entity.isSneaking();
        ModelBiped.ArmPose mainPose = resolveArmPose(entity, EnumHand.MAIN_HAND);
        ModelBiped.ArmPose offPose = resolveArmPose(entity, EnumHand.OFF_HAND);
        if (entity.getPrimaryHand() == EnumHandSide.RIGHT) {
            model.rightArmPose = mainPose;
            model.leftArmPose = offPose;
        } else {
            model.rightArmPose = offPose;
            model.leftArmPose = mainPose;
        }
    }

    private static ModelBiped.ArmPose resolveArmPose(EntityAutomaton entity, EnumHand hand) {
        ItemStack stack = entity.getHeldItem(hand);
        if (stack.isEmpty()) {
            return ModelBiped.ArmPose.EMPTY;
        }
        if (entity.getItemInUseCount() > 0 && entity.getActiveHand() == hand) {
            EnumAction action = stack.getItemUseAction();
            if (action == EnumAction.BLOCK) {
                return ModelBiped.ArmPose.BLOCK;
            }
            if (action == EnumAction.BOW) {
                return ModelBiped.ArmPose.BOW_AND_ARROW;
            }
        }
        return ModelBiped.ArmPose.ITEM;
    }

    @Override
    protected void applyRotations(EntityAutomaton entityLiving, float ageInTicks, float rotationYaw, float partialTicks) {
        super.applyRotations(entityLiving, ageInTicks, rotationYaw, partialTicks);
        if (guiPreviewRender) {
            return;
        }
        if (entityLiving.isDowned()) {
            GlStateManager.translate(0.0F, 0.12F, 0.0F);
            GlStateManager.rotate(90.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.translate(0.0F, -0.75F, 0.0F);
            return;
        }
        float wingAmt = entityLiving.getWingFlyingAmount(partialTicks);
        float swimAnim = computeEffectiveSwimAnim(entityLiving, partialTicks);
        if (wingAmt > 0.0F && !entityLiving.isInWater() && !entityLiving.isRiding()) {
            if (entityLiving.isHoverFlightActive()) {
                GlStateManager.rotate(-12.0F * wingAmt, 1.0F, 0.0F, 0.0F);
                GlStateManager.translate(0.0F, -0.15F * wingAmt, 0.0F);
            } else {
                float rawRoll = lerpAngle(
                        entityLiving.prevRenderYawOffset - entityLiving.prevRotationYaw,
                        entityLiving.renderYawOffset - entityLiving.rotationYaw,
                        partialTicks);
                float clampedRoll = MathHelper.clamp(MathHelper.wrapDegrees(rawRoll), -35.0F, 35.0F);
                float rawPitch = -lerpAngle(entityLiving.prevRotationPitch, entityLiving.rotationPitch, partialTicks) - 90.0F;
                float clampedPitch = MathHelper.clamp(rawPitch, -145.0F, -35.0F);
                GlStateManager.rotate(lerpAngle(0.0F, clampedRoll, wingAmt), 0.0F, 0.0F, 1.0F);
                GlStateManager.rotate(lerpAngle(0.0F, clampedPitch, wingAmt), 1.0F, 0.0F, 0.0F);
                float ease = wingAmt < 0.5F ? 2.0F * wingAmt * wingAmt : 1.0F - (float) Math.pow(-2.0F * wingAmt + 2.0F, 2) / 2.0F;
                GlStateManager.translate(0.0F, -1.2F * ease, 0.0F);
            }
        } else if (AquaAcrobaticsCompat.isLoaded() && swimAnim > 0.0F && !entityLiving.isRiding()) {
            float interpPitch = lerpAngle(entityLiving.prevRotationPitch, entityLiving.rotationPitch, partialTicks);
            float pitch = entityLiving.isInWater() ? -90.0F - interpPitch : -90.0F;
            GlStateManager.rotate(pitch * swimAnim, 1.0F, 0.0F, 0.0F);
            GlStateManager.translate(0.0F, -1.0F * swimAnim, 0.3F * swimAnim);
        }
    }

    private static float lerpAngle(float a, float b, float t) {
        float diff = ((b - a + 180.0F) % 360.0F + 360.0F) % 360.0F - 180.0F;
        return a + diff * t;
    }

    @Nullable
    @Override
    protected ResourceLocation getEntityTexture(EntityAutomaton entity) {
        return AutomatonSkinCache.resolveSkin(entity.getSkinName(), entity.isSlimModel());
    }
}
