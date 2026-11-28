package com.x4yi.automata.client;

import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import org.lwjgl.opengl.GL11;

import net.minecraft.client.model.ModelBase;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.layers.LayerArmorBase;
import net.minecraft.client.renderer.entity.layers.LayerRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.compat.WingsCompat;
import com.x4yi.automata.entity.EntityAutomaton;

@SideOnly(Side.CLIENT)
public final class LayerAutomatonWings implements LayerRenderer<EntityAutomaton> {

    private static final float SNEAK_Y_OFFSET = 0.2F;
    private static final double LIFT_DY_THRESHOLD = -0.04D;
    private static final double LAND_DY_THRESHOLD = -0.10D;
    private static final double DY_SMOOTH_OLD = 0.65D;
    private static final double DY_SMOOTH_NEW = 0.35D;
    private static final int PHASE_HYSTERESIS_TICKS = 3;

    private enum AnimPhase {
        IDLE, LIFT, GLIDE, LAND
    }

    private static final class BotWingState {
        Item itemRef;
        int metaSnapshot;
        Object form;
        Object animator;
        Object model;
        ResourceLocation texture;
        AnimPhase phase = AnimPhase.IDLE;
        AnimPhase pendingPhase = AnimPhase.IDLE;
        int pendingTicks;
        double smoothedDy;
        int lastTick = -1;
    }

    private static final class GlintWingModel extends ModelBase {
        Object activeModel;
        Object activeAnimator;

        @Override
        public void render(
                Entity e,
                float ls,
                float lsa,
                float d,
                float yh,
                float p,
                float s) {
            Method render = modelRenderMethod;
            if (render == null || activeModel == null || activeAnimator == null) {
                return;
            }
            try {
                render.invoke(activeModel, activeAnimator, d, s);
            } catch (Throwable t) {
                logErrorOnce(t);
            }
        }
    }

    private static final AtomicBoolean ERROR_LOGGED = new AtomicBoolean(false);
    private static volatile boolean reflectionInit;
    @Nullable
    private static Method viewsGetMethod;
    @Nullable
    private static Method viewGetFormMethod;
    @Nullable
    private static Method formCreateAnimatorMethod;
    @Nullable
    private static Method formGetModelMethod;
    @Nullable
    private static Method formGetTextureMethod;
    @Nullable
    private static Method animBeginIdleMethod;
    @Nullable
    private static Method animBeginLiftMethod;
    @Nullable
    private static Method animBeginGlideMethod;
    @Nullable
    private static Method animBeginLandMethod;
    @Nullable
    private static Method animUpdateMethod;
    @Nullable
    private static Method modelRenderMethod;

    private final RenderAutomaton renderer;
    private final java.util.Map<java.util.UUID, BotWingState> states = new java.util.HashMap<>();
    private final GlintWingModel glintModel = new GlintWingModel();
    private int lastWorldId = Integer.MIN_VALUE;

    public LayerAutomatonWings(RenderAutomaton renderer) {
        this.renderer = renderer;
    }

    @Override
    public void doRenderLayer(
            EntityAutomaton entity,
            float limbSwing,
            float limbSwingAmount,
            float partialTicks,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            float scale) {
        if (entity.isInvisible() || !WingsCompat.isLoaded()) {
            return;
        }
        int worldId = entity.world != null ? System.identityHashCode(entity.world) : Integer.MIN_VALUE;
        if (worldId != lastWorldId) {
            states.clear();
            lastWorldId = worldId;
        }
        ItemStack stack = entity.getEquippedFlightStack();
        if (stack.isEmpty() || !com.x4yi.automata.compat.flight.WingsFlightProvider.INSTANCE.isFlightItem(stack)) {
            states.remove(entity.getUniqueID());
            return;
        }
        ensureReflection();
        if (viewsGetMethod == null || modelRenderMethod == null) {
            return;
        }
        boolean preview = RenderAutomaton.isGuiPreviewRender();
        BotWingState state = resolveAndTickState(entity, stack, preview);
        if (state == null || state.texture == null || state.model == null || state.animator == null) {
            return;
        }

        renderer.bindTexture(state.texture);
        GlStateManager.pushMatrix();
        if (!preview && entity.isSneaking()) {
            GlStateManager.translate(0.0F, SNEAK_Y_OFFSET, 0.0F);
        }
        if (renderer.getMainModel() instanceof ModelPlayer playerModel) {
            playerModel.bipedBody.postRender(scale);
        }
        boolean cullWasEnabled = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        GlStateManager.enableCull();
        try {
            modelRenderMethod.invoke(state.model, state.animator, partialTicks, scale);
            if (stack.hasEffect()) {
                glintModel.activeModel = state.model;
                glintModel.activeAnimator = state.animator;
                try {
                    LayerArmorBase.renderEnchantedGlint(
                            renderer, entity, glintModel, limbSwing, limbSwingAmount,
                            partialTicks, partialTicks, netHeadYaw, headPitch, scale);
                } finally {
                    glintModel.activeModel = null;
                    glintModel.activeAnimator = null;
                    GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                }
            }
        } catch (Throwable t) {
            logErrorOnce(t);
        } finally {
            if (!cullWasEnabled) {
                GlStateManager.disableCull();
            }
            GlStateManager.popMatrix();
        }
    }

    @Nullable
    private BotWingState resolveAndTickState(EntityAutomaton entity, ItemStack stack, boolean preview) {
        try {
            java.util.UUID key = entity.getUniqueID();
            BotWingState state = states.get(key);
            boolean stackChanged = state == null || !isSameWingIdentity(state, stack);
            if (stackChanged) {
                Object view = viewsGetMethod.invoke(null, stack);
                if (view == null) {
                    states.remove(key);
                    return null;
                }
                Object form = viewGetFormMethod.invoke(view);
                if (form == null) {
                    states.remove(key);
                    return null;
                }
                if (state != null && state.form == form) {
                    state.itemRef = stack.getItem();
                    state.metaSnapshot = stack.isItemStackDamageable() ? 0 : stack.getMetadata();
                } else {
                    state = new BotWingState();
                    state.itemRef = stack.getItem();
                    state.metaSnapshot = stack.isItemStackDamageable() ? 0 : stack.getMetadata();
                    state.form = form;
                    state.animator = formCreateAnimatorMethod.invoke(form);
                    state.model = formGetModelMethod.invoke(form);
                    state.texture = (ResourceLocation) formGetTextureMethod.invoke(form);
                    states.put(key, state);
                }
            }

            if (!preview && state.lastTick != entity.ticksExisted) {
                int deltaTicks = state.lastTick < 0 ? 1 : Math.max(1, Math.min(4, entity.ticksExisted - state.lastTick));
                state.lastTick = entity.ticksExisted;
                for (int t = 0; t < deltaTicks; t++) {
                    animUpdateMethod.invoke(state.animator);
                }
                double rawDy = entity.posY - entity.prevPosY;
                if (Math.abs(rawDy) > 1.0E-4D || entity.onGround) {
                    state.smoothedDy = state.smoothedDy * DY_SMOOTH_OLD + rawDy * DY_SMOOTH_NEW;
                } else {
                    state.smoothedDy *= 0.92D;
                }
                AnimPhase desiredPhase;
                if (entity.isFlightActive() && !entity.isRiding()) {
                    desiredPhase = (entity.isHoverFlightActive() || state.smoothedDy >= LIFT_DY_THRESHOLD)
                            ? AnimPhase.LIFT
                            : AnimPhase.GLIDE;
                } else if (!entity.onGround && !entity.isRiding() && !entity.isInWater() && state.smoothedDy < LAND_DY_THRESHOLD) {
                    desiredPhase = AnimPhase.LAND;
                } else {
                    desiredPhase = AnimPhase.IDLE;
                }
                if (desiredPhase == state.phase) {
                    state.pendingPhase = desiredPhase;
                    state.pendingTicks = 0;
                } else {
                    if (desiredPhase == state.pendingPhase) {
                        state.pendingTicks++;
                    } else {
                        state.pendingPhase = desiredPhase;
                        state.pendingTicks = 1;
                    }
                    boolean immediate = desiredPhase == AnimPhase.IDLE && entity.onGround;
                    if (immediate || state.pendingTicks >= PHASE_HYSTERESIS_TICKS) {
                        state.phase = desiredPhase;
                        state.pendingTicks = 0;
                        switch (desiredPhase) {
                            case LIFT -> animBeginLiftMethod.invoke(state.animator);
                            case GLIDE -> animBeginGlideMethod.invoke(state.animator);
                            case LAND -> animBeginLandMethod.invoke(state.animator);
                            case IDLE -> animBeginIdleMethod.invoke(state.animator);
                        }
                    }
                }
            }
            return state;
        } catch (Throwable t) {
            logErrorOnce(t);
            return null;
        }
    }

    private static boolean isSameWingIdentity(BotWingState state, ItemStack stack) {
        if (state.itemRef != stack.getItem()) {
            return false;
        }
        int meta = stack.isItemStackDamageable() ? 0 : stack.getMetadata();
        return state.metaSnapshot == meta;
    }

    @Override
    public boolean shouldCombineTextures() {
        return false;
    }

    private static void ensureReflection() {
        if (reflectionInit) {
            return;
        }
        initReflectionSync();
    }

    private static synchronized void initReflectionSync() {
        if (reflectionInit) {
            return;
        }
        try {
            Class<?> viewsCls = Class.forName("me.paulf.wings.client.apparatus.FlightApparatusViews");
            Method viewsGet = viewsCls.getMethod("get", ItemStack.class);

            Class<?> viewCls = Class.forName("me.paulf.wings.client.apparatus.FlightApparatusView");
            Method viewGetForm = viewCls.getMethod("getForm");

            Class<?> formCls = Class.forName("me.paulf.wings.client.apparatus.WingForm");
            Method formCreateAnim = formCls.getMethod("createAnimator");
            Method formGetModel = formCls.getMethod("getModel");
            Method formGetTex = formCls.getMethod("getTexture");

            Class<?> animCls = Class.forName("me.paulf.wings.client.flight.Animator");
            Method beginIdle = animCls.getMethod("beginIdle");
            Method beginLift = animCls.getMethod("beginLift");
            Method beginGlide = animCls.getMethod("beginGlide");
            Method beginLand = animCls.getMethod("beginLand");
            Method update = animCls.getMethod("update");

            Class<?> modelCls = Class.forName("me.paulf.wings.client.model.ModelWings");
            Method modelRender = modelCls.getMethod("render", animCls, float.class, float.class);

            viewsGetMethod = viewsGet;
            viewGetFormMethod = viewGetForm;
            formCreateAnimatorMethod = formCreateAnim;
            formGetModelMethod = formGetModel;
            formGetTextureMethod = formGetTex;
            animBeginIdleMethod = beginIdle;
            animBeginLiftMethod = beginLift;
            animBeginGlideMethod = beginGlide;
            animBeginLandMethod = beginLand;
            animUpdateMethod = update;
            modelRenderMethod = modelRender;
        } catch (Throwable t) {
            logErrorOnce(t);
            viewsGetMethod = null;
            modelRenderMethod = null;
        }
        reflectionInit = true;
    }

    private static void logErrorOnce(Throwable t) {
        if (ERROR_LOGGED.compareAndSet(false, true)) {
            AutomataMod.LOGGER.warn("LayerAutomatonWings reflection/render error: {}", t.toString());
        }
    }
}
