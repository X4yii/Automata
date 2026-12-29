package com.x4yi.automata.world;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.util.DamageSource;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.entity.living.LivingSpawnEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.x4yi.automata.AutomataMod;
import com.x4yi.automata.compat.SrpCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.AutomatonRegistryRecord.LifecycleState;

@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID)
public final class AutomatonLifecycleGuard {

    public static final long BLOCKED_LOG_COOLDOWN_TICKS = 100L;
    private static final int MAX_STACK_FRAMES = 6;
    private static final int MAX_CHUNK_RECOVERY_DELTA = 2;
    private static final double WORLD_BORDER_LIMIT = 29999984.0D;

    private static final Map<UUID, Long> LAST_BLOCKED_LOG_TICK = new ConcurrentHashMap<>();

    public enum RemovalReason {
        FORCE_TERMINATED,
        DIMENSION_CHANGE,
        SRP_CONVERSION,
        EXTERNAL_UNAUTHORIZED
    }

    private AutomatonLifecycleGuard() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAllowDespawn(LivingSpawnEvent.AllowDespawn event) {
        if (event.getEntityLiving() instanceof EntityAutomaton) {
            event.setResult(Event.Result.DENY);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (event.isCanceled() || event.getWorld().isRemote) {
            return;
        }
        if (event.getEntity() instanceof EntityAutomaton bot) {
            bot.enablePersistence();
            AutomatonRegistryData registry = AutomatonRegistryData.get(event.getWorld());
            if (registry != null) {
                registry.recordActive(bot);
            }
        }
    }

    public static RemovalReason classifyServerSetDead(
            EntityAutomaton bot,
            boolean forceTerminating,
            boolean changingDimension) {
        boolean srpConversion = !forceTerminating
                && !changingDimension
                && !AutomataConfig.cothImmune
                && SrpCompat.isSrpLoaded()
                && SrpCompat.isSrpConversionRemoval(bot);
        return classifyServerSetDead(forceTerminating, changingDimension, AutomataConfig.cothImmune, srpConversion);
    }

    public static RemovalReason classifyServerSetDead(
            boolean forceTerminating,
            boolean changingDimension,
            boolean cothImmune,
            boolean srpConversionRemoval) {
        if (forceTerminating) {
            return RemovalReason.FORCE_TERMINATED;
        }
        if (changingDimension) {
            return RemovalReason.DIMENSION_CHANGE;
        }
        if (!cothImmune && srpConversionRemoval) {
            return RemovalReason.SRP_CONVERSION;
        }
        return RemovalReason.EXTERNAL_UNAUTHORIZED;
    }

    public static boolean handleServerSetDead(EntityAutomaton bot, RemovalReason reason) {
        if (reason == RemovalReason.DIMENSION_CHANGE) {
            return true;
        }
        if (reason == RemovalReason.FORCE_TERMINATED) {
            AutomatonRegistryData registry = AutomatonRegistryData.get(bot.world);
            if (registry != null) {
                registry.recordRemoval(bot, LifecycleState.TERMINATED, "FORCE_TERMINATED", "");
            }
            return true;
        }
        if (reason == RemovalReason.SRP_CONVERSION) {
            AutomatonRegistryData registry = AutomatonRegistryData.get(bot.world);
            if (registry != null) {
                String caller = resolveExternalCaller(Thread.currentThread().getStackTrace());
                registry.recordRemoval(bot, LifecycleState.SRP_CONVERTED, "SRP_CONVERSION", caller);
            }
            return true;
        }

        boolean protect = AutomataConfig.protectFromExternalRemoval;
        long now = bot.world.getTotalWorldTime();
        boolean shouldLog = shouldLogBlockedRemoval(bot.getUniqueID(), now);
        if (protect && !shouldLog) {
            return false;
        }

        String caller = resolveExternalCaller(Thread.currentThread().getStackTrace());
        if (shouldLog) {
            if (protect) {
                AutomataMod.LOGGER.warn(
                        "Blocked unauthorized setDead() on automaton {} (id={}, dim={}, pos={},{},{}) from {}",
                        bot.getUniqueID(),
                        bot.getEntityId(),
                        bot.world.provider.getDimension(),
                        MathHelper.floor(bot.posX),
                        MathHelper.floor(bot.posY),
                        MathHelper.floor(bot.posZ),
                        caller);
            } else {
                AutomataMod.LOGGER.warn(
                        "External setDead() on automaton {} (id={}, dim={}, pos={},{},{}) from {}; dropping inventory",
                        bot.getUniqueID(),
                        bot.getEntityId(),
                        bot.world.provider.getDimension(),
                        MathHelper.floor(bot.posX),
                        MathHelper.floor(bot.posY),
                        MathHelper.floor(bot.posZ),
                        caller);
            }
        }
        AutomatonRegistryData registry = AutomatonRegistryData.get(bot.world);
        if (registry != null) {
            if (protect) {
                registry.recordBlockedRemoval(bot, caller);
            } else {
                registry.recordRemoval(bot, LifecycleState.REMOVED_EXTERNAL, "EXTERNAL_SET_DEAD", caller);
            }
        }
        return !protect;
    }

    public static boolean shouldLogBlockedRemoval(UUID botUuid, long worldTime) {
        Long last = LAST_BLOCKED_LOG_TICK.get(botUuid);
        if (last != null && worldTime >= last && (worldTime - last) < BLOCKED_LOG_COOLDOWN_TICKS) {
            return false;
        }
        LAST_BLOCKED_LOG_TICK.put(botUuid, worldTime);
        return true;
    }

    public static float sanitizeDamageAmount(
            float amount,
            float currentHealth,
            float maxHealth,
            DamageSource source,
            boolean forceTerminating) {
        if (forceTerminating) {
            return amount;
        }
        if (Float.isNaN(amount) || amount <= 0.0F) {
            return 0.0F;
        }
        if (Float.isInfinite(amount) && source != DamageSource.OUT_OF_WORLD) {
            return Math.max(currentHealth + 1.0F, maxHealth);
        }
        return amount;
    }

    public static void ensureAddedToChunk(EntityAutomaton bot) {
        if (bot == null || bot.world == null || bot.world.isRemote || bot.isDead || bot.addedToChunk) {
            return;
        }
        if (!Double.isFinite(bot.posX) || !Double.isFinite(bot.posZ)
                || Math.abs(bot.posX) >= WORLD_BORDER_LIMIT
                || Math.abs(bot.posZ) >= WORLD_BORDER_LIMIT) {
            return;
        }
        int chunkX = MathHelper.floor(bot.posX) >> 4;
        int chunkZ = MathHelper.floor(bot.posZ) >> 4;
        Chunk loaded = bot.world.getChunkProvider().getLoadedChunk(chunkX, chunkZ);
        if (loaded != null) {
            loaded.addEntity(bot);
            return;
        }
        if (bot.world instanceof WorldServer worldServer
                && Math.abs(chunkX - bot.chunkCoordX) <= MAX_CHUNK_RECOVERY_DELTA
                && Math.abs(chunkZ - bot.chunkCoordZ) <= MAX_CHUNK_RECOVERY_DELTA) {
            Chunk recovered = worldServer.getChunk(chunkX, chunkZ);
            recovered.addEntity(bot);
        }
    }

    public static String resolveExternalCaller(StackTraceElement[] trace) {
        if (trace == null || trace.length == 0) {
            return "unknown";
        }
        StringBuilder sb = new StringBuilder();
        int appended = 0;
        for (StackTraceElement frame : trace) {
            if (frame == null) {
                continue;
            }
            String cls = frame.getClassName();
            if (cls.startsWith("java.lang.Thread")
                    || cls.equals(AutomatonLifecycleGuard.class.getName())
                    || cls.equals(EntityAutomaton.class.getName())) {
                continue;
            }
            if (appended > 0) {
                sb.append(" <- ");
            }
            sb.append(cls).append('#').append(frame.getMethodName()).append(':').append(frame.getLineNumber());
            appended++;
            if (appended >= MAX_STACK_FRAMES) {
                break;
            }
        }
        return appended == 0 ? "unknown" : sb.toString();
    }

    public static void onBotRemovedFromWorld(EntityAutomaton bot) {
        if (bot == null) {
            return;
        }
        LAST_BLOCKED_LOG_TICK.remove(bot.getUniqueID());
    }

    public static void clearCaches() {
        LAST_BLOCKED_LOG_TICK.clear();
    }
}
