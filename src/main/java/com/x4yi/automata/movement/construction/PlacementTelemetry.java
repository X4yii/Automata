package com.x4yi.automata.movement.construction;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

public final class PlacementTelemetry {

    private static final long LOG_THROTTLE_TICKS = 40L;

    private PlaceFailReason lastFailReason = PlaceFailReason.NONE;
    private long lastTargetPacked = Long.MIN_VALUE;
    private int consecutiveFailures;
    private int totalPlaced;
    private int totalFailed;
    private long lastLogTick = Long.MIN_VALUE;

    public void recordSuccess(long targetPacked) {
        this.lastFailReason = PlaceFailReason.NONE;
        this.lastTargetPacked = targetPacked;
        this.consecutiveFailures = 0;
        this.totalPlaced++;
    }

    public void recordFailure(long targetPacked, PlaceFailReason reason, EntityAutomaton bot, long worldTime) {
        if (this.lastTargetPacked == targetPacked) {
            this.consecutiveFailures++;
        } else {
            this.lastTargetPacked = targetPacked;
            this.consecutiveFailures = 1;
        }
        this.lastFailReason = reason == null ? PlaceFailReason.USE_REJECTED : reason;
        this.totalFailed++;
        if (AutomataConfig.debugMode && (lastLogTick == Long.MIN_VALUE || worldTime - lastLogTick >= LOG_THROTTLE_TICKS)) {
            lastLogTick = worldTime;
            AutomataMod.LOGGER.info(
                    "[Automata][PlaceFail] bot={} id={} reason={} fails={} target=({},{},{}) pos=({},{},{}) pitch={}",
                    bot.getName(),
                    bot.getEntityId(),
                    this.lastFailReason,
                    this.consecutiveFailures,
                    PackedPos.unpackX(targetPacked),
                    PackedPos.unpackY(targetPacked),
                    PackedPos.unpackZ(targetPacked),
                    String.format(java.util.Locale.ROOT, "%.2f", bot.posX),
                    String.format(java.util.Locale.ROOT, "%.2f", bot.posY),
                    String.format(java.util.Locale.ROOT, "%.2f", bot.posZ),
                    String.format(java.util.Locale.ROOT, "%.1f", bot.rotationPitch));
        }
    }

    public void resetConsecutive() {
        this.consecutiveFailures = 0;
    }

    public void clear() {
        this.lastFailReason = PlaceFailReason.NONE;
        this.lastTargetPacked = Long.MIN_VALUE;
        this.consecutiveFailures = 0;
    }

    public PlaceFailReason getLastFailReason() {
        return lastFailReason;
    }

    public long getLastTargetPacked() {
        return lastTargetPacked;
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public int getTotalPlaced() {
        return totalPlaced;
    }

    public int getTotalFailed() {
        return totalFailed;
    }
}
