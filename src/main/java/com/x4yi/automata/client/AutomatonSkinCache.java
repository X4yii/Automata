package com.x4yi.automata.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.tileentity.TileEntitySkull;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class AutomatonSkinCache {

    private static final ResourceLocation STEVE_SKIN = new ResourceLocation("textures/entity/steve.png");
    private static final ResourceLocation ALEX_SKIN = new ResourceLocation("textures/entity/alex.png");
    private static final int MAX_SKIN_CACHE_SIZE = 256;

    private static final Map<String, ResourceLocation> SKIN_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> PENDING_LOOKUPS = new ConcurrentHashMap<>();
    private static final ExecutorService SKIN_EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Automata-SkinLookup");
        t.setDaemon(true);
        return t;
    });

    private AutomatonSkinCache() {}

    static ResourceLocation resolveSkin(String skinName, boolean slimModel) {
        if (skinName != null && !skinName.isEmpty()) {
            ResourceLocation cached = SKIN_CACHE.get(skinName);
            if (cached != null) {
                return cached;
            }
            requestPlayerSkin(skinName);
        }
        return slimModel ? ALEX_SKIN : STEVE_SKIN;
    }

    private static void cacheSkin(String username, ResourceLocation location) {
        if (SKIN_CACHE.size() >= MAX_SKIN_CACHE_SIZE) {
            SKIN_CACHE.clear();
        }
        SKIN_CACHE.put(username, location);
    }

    private static void requestPlayerSkin(String username) {
        if (PENDING_LOOKUPS.putIfAbsent(username, Boolean.TRUE) != null) {
            return;
        }
        SKIN_EXECUTOR.submit(() -> {
            try {
                GameProfile profile = TileEntitySkull.updateGameProfile(new GameProfile(null, username));
                if (profile != null && profile.isComplete()) {
                    Minecraft.getMinecraft().addScheduledTask(() -> {
                        try {
                            Map<MinecraftProfileTexture.Type, MinecraftProfileTexture> textures =
                                    Minecraft.getMinecraft().getSkinManager().loadSkinFromCache(profile);
                            if (textures.containsKey(MinecraftProfileTexture.Type.SKIN)) {
                                ResourceLocation loc = Minecraft.getMinecraft().getSkinManager().loadSkin(
                                        textures.get(MinecraftProfileTexture.Type.SKIN),
                                        MinecraftProfileTexture.Type.SKIN);
                                cacheSkin(username, loc);
                            } else {
                                Minecraft.getMinecraft().getSkinManager().loadProfileTextures(
                                        profile,
                                        (typeIn, location, profileTexture) -> {
                                            if (typeIn == MinecraftProfileTexture.Type.SKIN) {
                                                cacheSkin(username, location);
                                            }
                                        },
                                        true);
                            }
                        } finally {
                            PENDING_LOOKUPS.remove(username);
                        }
                    });
                    return;
                }
                cacheSkin(username, DefaultPlayerSkin.getDefaultSkinLegacy());
            } catch (Exception ignored) {
                cacheSkin(username, DefaultPlayerSkin.getDefaultSkinLegacy());
            } finally {
                if (SKIN_CACHE.containsKey(username)) {
                    PENDING_LOOKUPS.remove(username);
                }
            }
        });
    }
}
