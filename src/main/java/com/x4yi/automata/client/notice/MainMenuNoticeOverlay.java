package com.x4yi.automata.client.notice;

import com.x4yi.x4ui.api.client.gui.IGraphics;
import com.x4yi.x4ui.client.gui.component.GuiButton;
import com.x4yi.x4ui.client.gui.component.GuiComponent;
import com.x4yi.x4ui.client.gui.component.GuiPanel;
import com.x4yi.x4ui.client.gui.overlay.ContainerAnchor;
import com.x4yi.x4ui.client.gui.overlay.IGuiOverlay;
import com.x4yi.x4ui.client.gui.overlay.OverlayContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.SoundEvents;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.LayoutBounds;
import com.x4yi.automata.client.notice.MainMenuNoticeLayout.Rect;
import com.x4yi.automata.config.AutomataConfig;

@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID, value = Side.CLIENT)
public final class MainMenuNoticeOverlay implements IGuiOverlay {

    private static volatile boolean dismissedThisSession;

    private final MainMenuNoticeAnimator animator = new MainMenuNoticeAnimator();
    private MainMenuNoticeRenderer renderer;
    private GuiPanel buttonBar;
    private GuiButton closeButton;
    private GuiButton dontShowButton;
    private LayoutBounds currentLayout;
    private int lastScreenW = -1;
    private int lastScreenH = -1;
    private MainMenuNoticeAnimator.Phase lastObservedPhase = MainMenuNoticeAnimator.Phase.HIDDEN;

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (AutomataMod.MOD_ID.equals(event.getModID())
                && DevNoticePolicy.shouldShowNotice(
                        AutomataConfig.dismissedDevNoticeVersion, AutomataMod.VERSION, false)) {
            dismissedThisSession = false;
        }
    }

    @Override
    public String getId() {
        return NoticeSceneSpec.OVERLAY_ID;
    }

    @Override
    public boolean matches(GuiScreen screen) {
        return screen instanceof GuiMainMenu;
    }

    @Override
    public ContainerAnchor getAnchor() {
        return ContainerAnchor.FULLSCREEN;
    }

    @Override
    public void init(GuiScreen screen, OverlayContext context) {
        int w = context.getScreenWidth();
        int h = context.getScreenHeight();
        currentLayout = MainMenuNoticeLayout.compute(w, h);
        lastScreenW = w;
        lastScreenH = h;

        buttonBar = new GuiPanel(0, 0, 1, NoticeSceneSpec.BUTTON_HEIGHT);
        buttonBar.setBackgroundColor(0);
        buttonBar.withBorder(0, 0);
        closeButton = GuiButton.of(tr("gui.automata.dev_notice.close", "Close"), () -> handleDismiss(false));
        dontShowButton = GuiButton.of(
                tr("gui.automata.dev_notice.dont_show", "Don't show again"),
                () -> handleDismiss(true))
                .withVariant(GuiButton.Variant.PRIMARY);
        buttonBar.addChild(closeButton);
        buttonBar.addChild(dontShowButton);
        applyButtonBounds(currentLayout);

        if (!DevNoticePolicy.shouldShowNotice(
                AutomataConfig.dismissedDevNoticeVersion, AutomataMod.VERSION, dismissedThisSession)) {
            if (animator.getPhase() != MainMenuNoticeAnimator.Phase.BREAKING_SIGNS
                    && animator.getPhase() != MainMenuNoticeAnimator.Phase.RUNNING_OUT) {
                animator.hideImmediately();
                lastObservedPhase = MainMenuNoticeAnimator.Phase.HIDDEN;
            }
            buttonBar.setVisible(false);
            return;
        }
        if (animator.isVisible()) {
            buttonBar.setVisible(currentLayout.fitsViewport() && animator.areButtonsInteractive());
        } else {
            animator.startEntrance(currentLayout);
            lastObservedPhase = animator.getPhase();
            buttonBar.setVisible(false);
        }
    }

    @Override
    public void update(GuiScreen screen, float deltaTime) {
        if (!animator.isVisible() || screen == null) {
            if (buttonBar != null) {
                buttonBar.setVisible(false);
            }
            return;
        }
        if (screen.width != lastScreenW || screen.height != lastScreenH || currentLayout == null) {
            currentLayout = MainMenuNoticeLayout.compute(screen.width, screen.height);
            lastScreenW = screen.width;
            lastScreenH = screen.height;
            applyButtonBounds(currentLayout);
        }
        if (!currentLayout.fitsViewport()) {
            if (buttonBar != null) {
                buttonBar.setVisible(false);
            }
            return;
        }
        animator.update(deltaTime, currentLayout);
        handlePhaseAudioTransitions();
        if (buttonBar != null) {
            buttonBar.setVisible(animator.areButtonsInteractive());
        }
    }

    @Override
    public void renderForeground(GuiScreen screen, IGraphics gfx, int mouseX, int mouseY, float partialTicks) {
        if (!animator.isVisible() || currentLayout == null || !currentLayout.fitsViewport() || screen == null) {
            return;
        }
        if (renderer == null) {
            renderer = new MainMenuNoticeRenderer();
        }
        renderer.render(gfx, animator, currentLayout, screen.width, screen.height, mouseX, mouseY);
    }

    @Override
    public GuiComponent getRootComponent() {
        return buttonBar;
    }

    @Override
    public void onClosed(GuiScreen screen) {
        if (animator.getPhase() != MainMenuNoticeAnimator.Phase.HIDDEN) {
            animator.hideImmediately();
            lastObservedPhase = MainMenuNoticeAnimator.Phase.HIDDEN;
        }
        buttonBar = null;
        closeButton = null;
        dontShowButton = null;
        currentLayout = null;
        lastScreenW = -1;
        lastScreenH = -1;
    }

    private void applyButtonBounds(LayoutBounds layout) {
        if (buttonBar == null || closeButton == null || dontShowButton == null) {
            return;
        }
        Rect closeRect = layout.closeButton();
        Rect dontRect = layout.dontShowButton();
        int left = Math.min(closeRect.x(), dontRect.x());
        int top = Math.min(closeRect.y(), dontRect.y());
        int totalW = Math.max(1, Math.max(closeRect.right(), dontRect.right()) - left);
        int totalH = Math.max(1, Math.max(closeRect.bottom(), dontRect.bottom()) - top);
        buttonBar.withPosition(left, top).withSize(totalW, totalH);
        closeButton.withPosition(closeRect.x() - left, closeRect.y() - top)
                .withSize(closeRect.width(), closeRect.height());
        dontShowButton.withPosition(dontRect.x() - left, dontRect.y() - top)
                .withSize(dontRect.width(), dontRect.height());
    }

    private void handleDismiss(boolean permanent) {
        if (!animator.areButtonsInteractive()) {
            return;
        }
        dismissedThisSession = true;
        if (permanent) {
            AutomataConfig.dismissedDevNoticeVersion = AutomataMod.VERSION;
            try {
                ConfigManager.sync(AutomataMod.MOD_ID, Config.Type.INSTANCE);
            } catch (Exception e) {
                AutomataMod.LOGGER.debug("Failed to persist dismissedDevNoticeVersion: {}", e.getMessage());
            }
        }
        playUiSound(SoundEvents.UI_BUTTON_CLICK, 1.0F);
        animator.triggerDismiss();
        lastObservedPhase = animator.getPhase();
        if (buttonBar != null) {
            buttonBar.setVisible(false);
        }
    }

    private void handlePhaseAudioTransitions() {
        MainMenuNoticeAnimator.Phase current = animator.getPhase();
        if (current == lastObservedPhase) {
            return;
        }
        if (current == MainMenuNoticeAnimator.Phase.PLACING_SIGNS) {
            playUiSound(SoundEvents.BLOCK_WOOD_PLACE, 1.05F);
        } else if (current == MainMenuNoticeAnimator.Phase.RUNNING_OUT) {
            playUiSound(SoundEvents.BLOCK_WOOD_BREAK, 1.0F);
        }
        lastObservedPhase = current;
    }

    private static void playUiSound(net.minecraft.util.SoundEvent sound, float pitch) {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getSoundHandler() != null) {
                mc.getSoundHandler().playSound(PositionedSoundRecord.getMasterRecord(sound, pitch));
            }
        } catch (Exception ignored) {
        }
    }

    private static String tr(String key, String fallback) {
        return I18n.hasKey(key) ? I18n.format(key) : fallback;
    }
}
