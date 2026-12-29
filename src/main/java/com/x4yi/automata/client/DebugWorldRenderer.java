package com.x4yi.automata.client;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.opengl.GL11;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.client.debug.DebugSyncClient;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.item.ItemAutomaDevStaff;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID, value = Side.CLIENT)
public final class DebugWorldRenderer {

    private static final float GOLDEN_RATIO_CONJUGATE = 0.61803398875F;
    private static final float VISIBLE_PASS_ALPHA = 1.0F;
    private static final float OCCLUDED_PASS_ALPHA = 0.25F;
    private static final float BOT_OUTLINE_LINE_WIDTH = 2.4F;
    private static final float PATH_LINE_WIDTH = 2.2F;
    private static final float BREAK_HEAD_LINE_WIDTH = 2.6F;
    private static final float BREAK_VOLUME_LINE_WIDTH = 1.6F;
    private static final float RESERVATION_LINE_WIDTH = 1.5F;
    private static final float DEFAULT_LINE_WIDTH = 1.0F;

    private static final float[] COLOR_SCRATCH = new float[3];

    private DebugWorldRenderer() {}

    @SubscribeEvent
    public static void onRenderWorldLast(RenderWorldLastEvent event) {
        if (!AutomataConfig.debugMode) {
            if (DebugSyncClient.hasCachedData()) {
                DebugSyncClient.clear();
            }
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.player;
        if (player == null || mc.world == null) {
            return;
        }
        ItemStack held = player.getHeldItemMainhand();
        if (held.isEmpty() || !(held.getItem() instanceof ItemAutomaDevStaff)) {
            if (DebugSyncClient.hasCachedData()) {
                DebugSyncClient.clear();
            }
            return;
        }
        DebugSyncClient.maybeRequestSync(mc);

        double camX = player.lastTickPosX + (player.posX - player.lastTickPosX) * event.getPartialTicks();
        double camY = player.lastTickPosY + (player.posY - player.lastTickPosY) * event.getPartialTicks();
        double camZ = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * event.getPartialTicks();

        GlStateManager.pushMatrix();
        GlStateManager.translate(-camX, -camY, -camZ);
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ZERO);

        try {
            GlStateManager.enableDepth();
            GlStateManager.depthMask(false);
            renderDebugScene(mc, player, event.getPartialTicks(), VISIBLE_PASS_ALPHA);

            GlStateManager.disableDepth();
            renderDebugScene(mc, player, event.getPartialTicks(), OCCLUDED_PASS_ALPHA);
        } finally {
            GlStateManager.glLineWidth(DEFAULT_LINE_WIDTH);
            GlStateManager.depthMask(true);
            GlStateManager.enableDepth();
            GlStateManager.disableBlend();
            GlStateManager.enableTexture2D();
            GlStateManager.popMatrix();
        }
    }

    private static void renderDebugScene(
            Minecraft mc,
            EntityPlayer player,
            float partialTicks,
            float alphaScale) {
        for (Entity entity : mc.world.loadedEntityList) {
            if (!(entity instanceof EntityAutomaton clientBot) || clientBot.isDead) {
                continue;
            }
            if (player.getDistanceSq(clientBot) > DebugSyncClient.MAX_DEBUG_DISTANCE_SQ) {
                continue;
            }

            computeBotColor(clientBot.getEntityId(), COLOR_SCRATCH);
            float r = COLOR_SCRATCH[0];
            float g = COLOR_SCRATCH[1];
            float b = COLOR_SCRATCH[2];

            renderBotOutline(clientBot, partialTicks, r, g, b, alphaScale);

            DebugSyncClient.BotSnapshot snapshot = DebugSyncClient.getBotSnapshot(clientBot.getEntityId());
            if (snapshot == null) {
                continue;
            }
            if (snapshot.path != null && !snapshot.path.isEmpty()) {
                renderPath(clientBot, partialTicks, snapshot.path, snapshot.headBreakTarget, r, g, b, alphaScale);
            }
            if (snapshot.headBreakTarget != Long.MIN_VALUE) {
                renderPlannedBreakBlocks(snapshot, r, g, b, alphaScale);
            }
            if (snapshot.placeFailTarget != Long.MIN_VALUE && snapshot.placeFailCount > 0) {
                renderPlaceFailureBox(snapshot.placeFailTarget, alphaScale);
            }
        }
        renderReservationGroups(DebugSyncClient.getReservationGroups(), alphaScale);
    }

    private static void renderPlaceFailureBox(long packedTarget, float alphaScale) {
        int x = PackedPos.unpackX(packedTarget);
        int y = PackedPos.unpackY(packedTarget);
        int z = PackedPos.unpackZ(packedTarget);
        GlStateManager.glLineWidth(2.6F);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        emitBoxLines(buf, x - 0.02D, y - 0.02D, z - 0.02D, x + 1.02D, y + 1.02D, z + 1.02D, 1.0F, 0.22F, 0.12F, 0.95F * alphaScale);
        tess.draw();
    }

    static void computeBotColor(int entityId, float[] outRgb) {
        float hue = (0.14F + (entityId & 0x7FFFFFFF) * GOLDEN_RATIO_CONJUGATE) % 1.0F;
        int rgb = java.awt.Color.HSBtoRGB(hue, 0.90F, 1.0F);
        outRgb[0] = ((rgb >> 16) & 0xFF) / 255.0F;
        outRgb[1] = ((rgb >> 8) & 0xFF) / 255.0F;
        outRgb[2] = (rgb & 0xFF) / 255.0F;
    }

    private static void renderBotOutline(EntityAutomaton bot, float partialTicks, float r, float g, float b, float alphaScale) {
        double ix = bot.lastTickPosX + (bot.posX - bot.lastTickPosX) * partialTicks - bot.posX;
        double iy = bot.lastTickPosY + (bot.posY - bot.lastTickPosY) * partialTicks - bot.posY;
        double iz = bot.lastTickPosZ + (bot.posZ - bot.lastTickPosZ) * partialTicks - bot.posZ;
        AxisAlignedBB box = bot.getEntityBoundingBox().offset(ix, iy, iz).grow(0.05D);

        GlStateManager.glLineWidth(BOT_OUTLINE_LINE_WIDTH);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        emitBoxLines(buf, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, r, g, b, 0.95F * alphaScale);
        tess.draw();
    }

    private static void renderPath(
            EntityAutomaton bot,
            float partialTicks,
            PathResult path,
            long headTarget,
            float r,
            float g,
            float b,
            float alphaScale) {
        double botX = bot.lastTickPosX + (bot.posX - bot.lastTickPosX) * partialTicks;
        double botY = bot.lastTickPosY + (bot.posY - bot.lastTickPosY) * partialTicks + 0.15D;
        double botZ = bot.lastTickPosZ + (bot.posZ - bot.lastTickPosZ) * partialTicks;

        GlStateManager.glLineWidth(PATH_LINE_WIDTH);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        buf.pos(botX, botY, botZ).color(r, g, b, 0.55F * alphaScale).endVertex();

        for (int i = 0; i < path.length(); i++) {
            long step = path.getStep(i);
            double x = PackedPos.unpackX(step) + 0.5D;
            double y = PackedPos.unpackY(step) + 0.22D;
            double z = PackedPos.unpackZ(step) + 0.5D;
            byte action = path.getAction(i);
            float sr = r;
            float sg = g;
            float sb = b;
            if (action == PathNodeAction.PILLAR_UP || action == PathNodeAction.BRIDGE) {
                sr = 1.0F;
                sg = 0.85F;
                sb = 0.20F;
            } else if (action == PathNodeAction.BREAK_THROUGH) {
                sr = 1.0F;
                sg = 0.30F;
                sb = 0.25F;
            } else if (action == PathNodeAction.SPRINT_JUMP) {
                sr = 0.30F;
                sg = 0.95F;
                sb = 1.0F;
            } else if (action == PathNodeAction.FLY || action == PathNodeAction.GLIDE_DOWN) {
                sr = 0.75F;
                sg = 0.45F;
                sb = 1.0F;
            }
            buf.pos(x, y, z).color(sr, sg, sb, 0.92F * alphaScale).endVertex();
        }
        if (headTarget != Long.MIN_VALUE) {
            buf.pos(
                    PackedPos.unpackX(headTarget) + 0.5D,
                    PackedPos.unpackY(headTarget) + 0.5D,
                    PackedPos.unpackZ(headTarget) + 0.5D)
                    .color(r, g, b, 0.65F * alphaScale)
                    .endVertex();
        }
        tess.draw();
    }

    private static void renderPlannedBreakBlocks(
            DebugSyncClient.BotSnapshot snapshot,
            float r,
            float g,
            float b,
            float alphaScale) {
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();

        long head = snapshot.headBreakTarget;
        double hx = PackedPos.unpackX(head);
        double hy = PackedPos.unpackY(head);
        double hz = PackedPos.unpackZ(head);
        GlStateManager.glLineWidth(BREAK_HEAD_LINE_WIDTH);
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        emitBoxLines(buf, hx - 0.01D, hy - 0.01D, hz - 0.01D, hx + 1.01D, hy + 1.01D, hz + 1.01D, r, g, b, 0.98F * alphaScale);
        tess.draw();

        if (snapshot.breakEdges.size() <= 0) {
            return;
        }
        GlStateManager.glLineWidth(BREAK_VOLUME_LINE_WIDTH);
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        float edgeAlpha = 0.72F * alphaScale;
        snapshot.breakEdges.forEach((x1, y1, z1, x2, y2, z2) -> {
            buf.pos(x1, y1, z1).color(r, g, b, edgeAlpha).endVertex();
            buf.pos(x2, y2, z2).color(r, g, b, edgeAlpha).endVertex();
        });
        tess.draw();
    }

    private static void renderReservationGroups(List<DebugSyncClient.ReservationGroup> groups, float alphaScale) {
        if (groups.isEmpty()) {
            return;
        }
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.glLineWidth(RESERVATION_LINE_WIDTH);
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        float alpha = 0.55F * alphaScale;
        for (int i = 0, n = groups.size(); i < n; i++) {
            DebugSyncClient.ReservationGroup group = groups.get(i);
            computeBotColor(group.ownerEntityId, COLOR_SCRATCH);
            float r = COLOR_SCRATCH[0];
            float g = COLOR_SCRATCH[1];
            float b = COLOR_SCRATCH[2];
            group.edges.forEach((x1, y1, z1, x2, y2, z2) -> {
                buf.pos(x1, y1, z1).color(r, g, b, alpha).endVertex();
                buf.pos(x2, y2, z2).color(r, g, b, alpha).endVertex();
            });
        }
        tess.draw();
    }

    private static void emitBoxLines(
            BufferBuilder buf,
            double minX,
            double minY,
            double minZ,
            double maxX,
            double maxY,
            double maxZ,
            float r,
            float g,
            float b,
            float a) {
        buf.pos(minX, minY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, minY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, minY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, minY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, minY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, minY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, minY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, minY, minZ).color(r, g, b, a).endVertex();
        buf.pos(minX, maxY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, maxY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, maxY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, maxY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, maxY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, maxY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, maxY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, maxY, minZ).color(r, g, b, a).endVertex();
        buf.pos(minX, minY, minZ).color(r, g, b, a).endVertex();
        buf.pos(minX, maxY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, minY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, maxY, minZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, minY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(maxX, maxY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, minY, maxZ).color(r, g, b, a).endVertex();
        buf.pos(minX, maxY, maxZ).color(r, g, b, a).endVertex();
    }
}
