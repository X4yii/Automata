package com.x4yi.automata.compat;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import com.x4yi.x4ui.common.network.UINetwork;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.FakePlayerService;

public final class ClaimProtectionCompat {

    private static final long OWNER_ALERT_COOLDOWN_TICKS = 100L;
    private static final Map<UUID, Long> LAST_ALERT_TICK = new ConcurrentHashMap<>();

    private ClaimProtectionCompat() {}

    public static boolean canModifyBlock(WorldServer world, EntityAutomaton bot, BlockPos pos) {
        if (world == null || bot == null || pos == null || !world.isBlockLoaded(pos)) {
            return false;
        }
        if (FakePlayerService.isBlockProtectedForBot(world, bot, pos)) {
            notifyOwnerRateLimited(world, bot.getOwnerUuid(), world.getTotalWorldTime());
            return false;
        }
        return true;
    }

    public static boolean canPlaceBlock(
            WorldServer world,
            EntityAutomaton bot,
            BlockPos pos,
            @Nullable IBlockState placedState) {
        if (world == null || bot == null || pos == null || !world.isBlockLoaded(pos)) {
            return false;
        }
        if (FakePlayerService.isBlockProtectedForBot(world, bot, pos)) {
            notifyOwnerRateLimited(world, bot.getOwnerUuid(), world.getTotalWorldTime());
            return false;
        }
        return true;
    }

    public static void clearAlerts() {
        LAST_ALERT_TICK.clear();
    }

    private static void notifyOwnerRateLimited(WorldServer world, @Nullable UUID ownerUuid, long worldTime) {
        if (ownerUuid == null) {
            return;
        }
        Long last = LAST_ALERT_TICK.get(ownerUuid);
        if (last != null && (worldTime - last) < OWNER_ALERT_COOLDOWN_TICKS) {
            return;
        }
        if (LAST_ALERT_TICK.size() >= 256) {
            LAST_ALERT_TICK.clear();
        }
        LAST_ALERT_TICK.put(ownerUuid, worldTime);
        MinecraftServer server = world.getMinecraftServer();
        EntityPlayerMP mpOwner = server != null ? server.getPlayerList().getPlayerByUUID(ownerUuid) : null;
        if (mpOwner != null) {
            UINetwork.sendToast(
                    mpOwner,
                    "Automata",
                    net.minecraft.util.text.translation.I18n.translateToLocal("message.automata.claim_protected"),
                    2.5F);
        }
    }
}
