package com.x4yi.automata.client.gui;

import javax.annotation.Nullable;

import com.x4yi.x4ui.api.client.gui.IGraphics;
import com.x4yi.x4ui.client.gui.base.GuiBaseContainer;
import com.x4yi.x4ui.client.gui.component.GuiSlot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.inventory.Slot;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import org.lwjgl.opengl.GL11;

@SideOnly(Side.CLIENT)
public final class AutomatonGuiSlot extends GuiSlot {

    public enum SlotKind {
        NONE(null),
        HELMET("minecraft:items/empty_armor_slot_helmet"),
        CHESTPLATE("minecraft:items/empty_armor_slot_chestplate"),
        LEGGINGS("minecraft:items/empty_armor_slot_leggings"),
        BOOTS("minecraft:items/empty_armor_slot_boots"),
        MAINHAND(null),
        OFFHAND("minecraft:items/empty_armor_slot_shield"),
        BACKPACK(null),
        BAUBLE_AMULET(null),
        BAUBLE_RING(null),
        BAUBLE_BELT(null),
        BAUBLE_HEAD(null),
        BAUBLE_BODY(null),
        BAUBLE_CHARM(null),
        BAUBLE_TRINKET(null);

        @Nullable
        final String vanillaSprite;

        SlotKind(@Nullable String vanillaSprite) {
            this.vanillaSprite = vanillaSprite;
        }
    }

    private static final int SILHOUETTE_COLOR = 0x58B8BCC8;
    private static final int SILHOUETTE_INNER = 0x38888C98;

    private final SlotKind kind;

    public AutomatonGuiSlot(Slot slot, GuiBaseContainer containerScreen, SlotKind kind) {
        super(slot, containerScreen);
        this.kind = kind == null ? SlotKind.NONE : kind;
    }

    public static AutomatonGuiSlot armor(int armorIndex, Slot slot, GuiBaseContainer screen) {
        SlotKind kind = switch (armorIndex) {
            case 0 -> SlotKind.HELMET;
            case 1 -> SlotKind.CHESTPLATE;
            case 2 -> SlotKind.LEGGINGS;
            default -> SlotKind.BOOTS;
        };
        return new AutomatonGuiSlot(slot, screen, kind);
    }

    public static AutomatonGuiSlot handOrBackpack(int index, Slot slot, GuiBaseContainer screen) {
        SlotKind kind = switch (index) {
            case 4 -> SlotKind.MAINHAND;
            case 5 -> SlotKind.OFFHAND;
            case 6 -> SlotKind.BACKPACK;
            default -> SlotKind.NONE;
        };
        return new AutomatonGuiSlot(slot, screen, kind);
    }

    public static AutomatonGuiSlot bauble(String typeName, Slot slot, GuiBaseContainer screen) {
        SlotKind kind = switch (typeName) {
            case "AMULET" -> SlotKind.BAUBLE_AMULET;
            case "RING" -> SlotKind.BAUBLE_RING;
            case "BELT" -> SlotKind.BAUBLE_BELT;
            case "HEAD" -> SlotKind.BAUBLE_HEAD;
            case "BODY" -> SlotKind.BAUBLE_BODY;
            case "CHARM" -> SlotKind.BAUBLE_CHARM;
            default -> SlotKind.BAUBLE_TRINKET;
        };
        return new AutomatonGuiSlot(slot, screen, kind);
    }

    @Override
    protected void renderSelf(IGraphics gfx, int mouseX, int mouseY, float partialTicks) {
        super.renderSelf(gfx, mouseX, mouseY, partialTicks);
        Slot slot = getSlot();
        if (kind == SlotKind.NONE || slot == null || slot.getHasStack()) {
            return;
        }
        int x = getAbsoluteX() + 1;
        int y = getAbsoluteY() + 1;
        if (kind.vanillaSprite != null) {
            renderAtlasSprite(x, y, kind.vanillaSprite);
            return;
        }
        renderSilhouette(gfx, x, y, kind);
    }

    private static void renderAtlasSprite(int x, int y, String spriteName) {
        Minecraft mc = Minecraft.getMinecraft();
        TextureAtlasSprite sprite = mc.getTextureMapBlocks().getAtlasSprite(spriteName);
        if (sprite == null) {
            return;
        }
        boolean prevBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        GlStateManager.enableBlend();
        try {
            GlStateManager.color(0.85F, 0.85F, 0.90F, 0.72F);
            Tessellator tess = Tessellator.getInstance();
            BufferBuilder buf = tess.getBuffer();
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
            buf.pos(x, y + 16, 0).tex(sprite.getMinU(), sprite.getMaxV()).endVertex();
            buf.pos(x + 16, y + 16, 0).tex(sprite.getMaxU(), sprite.getMaxV()).endVertex();
            buf.pos(x + 16, y, 0).tex(sprite.getMaxU(), sprite.getMinV()).endVertex();
            buf.pos(x, y, 0).tex(sprite.getMinU(), sprite.getMinV()).endVertex();
            tess.draw();
        } finally {
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            if (!prevBlend) {
                GlStateManager.disableBlend();
            }
        }
    }

    private static void renderSilhouette(IGraphics gfx, int x, int y, SlotKind kind) {
        switch (kind) {
            case MAINHAND:
                for (int i = 0; i < 8; i++) {
                    gfx.drawRect(x + 11 - i, y + 3 + i, 2, 2, SILHOUETTE_COLOR);
                }
                gfx.drawRect(x + 3, y + 9, 4, 1, SILHOUETTE_COLOR);
                gfx.drawRect(x + 6, y + 10, 1, 3, SILHOUETTE_COLOR);
                gfx.drawRect(x + 3, y + 12, 2, 2, SILHOUETTE_COLOR);
                break;
            case BACKPACK:
                gfx.drawRect(x + 4, y + 2, 8, 2, SILHOUETTE_INNER);
                gfx.drawRect(x + 3, y + 4, 10, 10, SILHOUETTE_COLOR);
                gfx.drawRect(x + 5, y + 6, 6, 3, SILHOUETTE_INNER);
                gfx.drawRect(x + 7, y + 9, 2, 2, SILHOUETTE_COLOR);
                break;
            case BAUBLE_AMULET:
                gfx.drawRect(x + 5, y + 2, 6, 1, SILHOUETTE_COLOR);
                gfx.drawRect(x + 4, y + 3, 1, 3, SILHOUETTE_COLOR);
                gfx.drawRect(x + 11, y + 3, 1, 3, SILHOUETTE_COLOR);
                gfx.drawRect(x + 5, y + 6, 6, 1, SILHOUETTE_COLOR);
                gfx.drawRect(x + 6, y + 8, 4, 5, SILHOUETTE_COLOR);
                gfx.drawRect(x + 7, y + 9, 2, 3, SILHOUETTE_INNER);
                break;
            case BAUBLE_RING:
                gfx.drawRect(x + 5, y + 4, 6, 2, SILHOUETTE_COLOR);
                gfx.drawRect(x + 4, y + 6, 2, 4, SILHOUETTE_COLOR);
                gfx.drawRect(x + 10, y + 6, 2, 4, SILHOUETTE_COLOR);
                gfx.drawRect(x + 5, y + 10, 6, 2, SILHOUETTE_COLOR);
                gfx.drawRect(x + 7, y + 3, 2, 2, SILHOUETTE_INNER);
                break;
            case BAUBLE_BELT:
                gfx.drawRect(x + 2, y + 6, 12, 4, SILHOUETTE_COLOR);
                gfx.drawRect(x + 6, y + 5, 4, 6, SILHOUETTE_INNER);
                gfx.drawRect(x + 7, y + 7, 2, 2, SILHOUETTE_COLOR);
                break;
            case BAUBLE_HEAD:
                gfx.drawRect(x + 3, y + 5, 2, 4, SILHOUETTE_COLOR);
                gfx.drawRect(x + 7, y + 4, 2, 5, SILHOUETTE_COLOR);
                gfx.drawRect(x + 11, y + 5, 2, 4, SILHOUETTE_COLOR);
                gfx.drawRect(x + 3, y + 9, 10, 3, SILHOUETTE_COLOR);
                break;
            case BAUBLE_BODY:
                gfx.drawRect(x + 4, y + 3, 8, 3, SILHOUETTE_COLOR);
                gfx.drawRect(x + 3, y + 6, 10, 5, SILHOUETTE_COLOR);
                gfx.drawRect(x + 5, y + 11, 6, 2, SILHOUETTE_INNER);
                break;
            case BAUBLE_CHARM:
                gfx.drawRect(x + 7, y + 3, 2, 10, SILHOUETTE_COLOR);
                gfx.drawRect(x + 3, y + 7, 10, 2, SILHOUETTE_COLOR);
                gfx.drawRect(x + 5, y + 5, 6, 6, SILHOUETTE_INNER);
                break;
            case BAUBLE_TRINKET:
            default:
                gfx.drawRect(x + 7, y + 3, 2, 2, SILHOUETTE_COLOR);
                gfx.drawRect(x + 5, y + 5, 6, 6, SILHOUETTE_COLOR);
                gfx.drawRect(x + 7, y + 11, 2, 2, SILHOUETTE_COLOR);
                break;
        }
    }
}
