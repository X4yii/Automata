
package com.x4yi.automata.config;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import com.x4yi.automata.AutomataMod;

@Config(modid = AutomataMod.MOD_ID, name = AutomataMod.MOD_ID)
@Mod.EventBusSubscriber(modid = AutomataMod.MOD_ID)
public final class AutomataConfig {

    @Config.Comment("Shows technical AI state in the GUI and renders A* paths and SquadBlackboard reservations in-world.")
    public static boolean debugMode = false;

    @Config.Comment("Maximum concurrent worker threads for asynchronous A* pathfinding and area scans.")
    @Config.RangeInt(min = 1, max = 64)
    public static int maxPathfindingThreads = 4;

    @Config.Comment("Dynamically scales non-critical AI, inventory, and cache refresh intervals when server MSPT rises.")
    public static boolean adaptiveTpsThrottling = true;

    @Config.Comment("Minimum free gap in blocks kept between allied automata to avoid crowding and collision spam.")
    @Config.RangeDouble(min = 0.0D, max = 3.0D)
    public static double allySeparationGap = 0.5D;

    @Config.Comment("Maximum active automata allowed per player (0 = unlimited).")
    @Config.RangeInt(min = 0, max = 256)
    public static int maxBotsPerPlayer = 8;

    @Config.Comment("Chunk loading radius around each active automaton (1 = 3x3 chunks, 0 = only current chunk).")
    @Config.RangeInt(min = 0, max = 4)
    public static int chunkLoadRadius = 1;

    @Config.Comment("[WIP] Allows automata to pillar up, bridge, or break-through blocks outside work areas during pathfinding.")
    public static boolean allowTerrainModificationInPathing = true;

    @Config.Comment("Chunk rarity for natural automaton camps in the Overworld (higher = rarer, 0 = disabled).")
    @Config.RangeInt(min = 0, max = 2000)
    public static int campSpawnRarity = 240;

    @Config.Comment("Ignore passive animals by default when automata look for combat targets.")
    public static boolean ignoreAnimals = true;

    @Config.Comment("Ignore calm neutral mobs (such as non-angry Endermen, Zombie Pigmen, Wolves) unless provoked.")
    public static boolean ignoreCalmNeutrals = true;

    @Config.Comment("Prevents automata from trampling farmland/crops when jumping unless another mod already cancels the event.")
    public static boolean preventAutomatonCropTrampling = true;

    @Config.Comment("Horizontal and vertical scan radius in blocks when the Mine job searches for nearby exposed ores.")
    @Config.RangeInt(min = 4, max = 48)
    public static int mineSearchRadius = 16;

    @Config.Comment("Maximum distance in blocks from the owner that a Miner bot is allowed to accept ore targets.")
    @Config.RangeInt(min = 6, max = 48)
    public static int mineOwnerLeash = 18;

    @Config.Comment("Maximum solid cover blocks in front of an ore that a Miner bot will dig through to reach it.")
    @Config.RangeInt(min = 0, max = 4)
    public static int minerMaxDigDepth = 2;

    @Config.Comment("Ticks without moving closer or damaging the target block before the Miner marks a target as stalled.")
    @Config.RangeInt(min = 20, max = 300)
    public static int minerStallTimeoutTicks = 60;

    @Config.Comment("Maximum cells scanned per tick during budgeted work scans (Miner, Lumberjack).")
    @Config.RangeInt(min = 256, max = 16384)
    public static int workScanBudgetPerTick = 2048;

    @Config.Comment("Base blacklist duration in ticks for failed work targets before exponential backoff.")
    @Config.RangeInt(min = 20, max = 1200)
    public static int workBlacklistBaseTicks = 200;

    @Config.Comment("Maximum blacklist duration in ticks for repeatedly unreachable work targets.")
    @Config.RangeInt(min = 100, max = 12000)
    public static int workBlacklistMaxTicks = 2400;

    @Config.Comment("Vertical delta-Y squared weight in TargetScorer for work jobs.")
    @Config.RangeDouble(min = 0.5D, max = 20.0D)
    public static double targetScoreVerticalWeight = 3.0D;

    @Config.Comment("Penalty per solid obstacle along line-of-sight in TargetScorer for work jobs.")
    @Config.RangeDouble(min = 0.0D, max = 100.0D)
    public static double targetScoreObstacleWeight = 12.0D;

    @Config.Comment("Maximum tunnel length in blocks allowed for player-commanded TunnelJob.")
    @Config.RangeInt(min = 4, max = 256)
    public static int tunnelMaxLength = 64;

    @Config.Comment("Maximum tree height in blocks accepted by NaturalTreeClassifier.")
    @Config.RangeInt(min = 6, max = 64)
    public static int maxNaturalTreeHeight = 36;

    @Config.Comment("Maximum horizontal tree span in blocks accepted by NaturalTreeClassifier.")
    @Config.RangeInt(min = 3, max = 24)
    public static int maxNaturalTreeWidth = 14;

    @Config.Comment("Minimum decayable leaf blocks near a log cluster for NaturalTreeClassifier.")
    @Config.RangeInt(min = 1, max = 32)
    public static int minNaturalTreeLeaves = 4;

    @Config.Comment("Maximum height above local ground level allowed for RoamJob waypoints.")
    @Config.RangeInt(min = 1, max = 16)
    public static int roamMaxHeightAboveGround = 4;

    @Config.Comment("When true, automata owned by a player with client-side dynamic lights (e.g. OptiFine) hold a torch in offhand outside combat.")
    public static boolean preferTorchOffhandForDynamicLightOwners = false;

    @Config.Comment("Client-side dynamic light providers checked on join/settings-close. Format: 'modid' or 'modid:ClassName#methodName'.")
    public static String[] dynamicLightProviders = {
            "optifine:Config#isDynamicLights",
            "celeritasdynamiclights",
            "nothiriumdynamiclights",
            "dynamiclights_celeritas"
    };

    @Config.Comment("Extra item registry IDs treated as offhand torches for dynamic lighting.")
    public static String[] offhandTorchItems = {};

    @Config.Comment("Default entity ID blacklist copied to newly spawned automata.")
    public static String[] defaultEntityBlacklist = {
            "minecraft:villager",
            "minecraft:iron_golem",
            "minecraft:squid",
            "minecraft:bat",
            "minecraft:armor_stand"
    };

    @Config.Comment("Block IDs (modid:block) that automata will never break or harvest.")
    public static String[] blockBlacklist = {
            "minecraft:mob_spawner",
            "minecraft:bedrock"
    };

    @Config.Comment("Use an owner-derived FakePlayer identity so claim protection mods evaluate the owner's permissions. Disabled by default to avoid inheriting owner OP permissions.")
    public static boolean useOwnerIdentity = false;

    @Config.Comment("Allow automata to continue working when their owner is offline (if false, automata pause when owner is offline or dead).")
    public static boolean workWhenOwnerOffline = false;

    @Config.Comment("Blocks unauthorized external setDead() calls on server-side automata (e.g. despawners, lag cleaners, entity caps) and logs the caller.")
    public static boolean protectFromExternalRemoval = true;

    @Config.Name("CothImmune")
    @Config.Comment("Makes automata natively immune to Scape and Run: Parasites COTH infection via SRP's immune list and srpcothimmunity tag.")
    public static boolean cothImmune = true;

    @Config.Comment("Utility AI hysteresis bonus added to the currently active behavior.")
    @Config.RangeDouble(min = 0.0D, max = 1.0D)
    public static double arbiterHysteresisBonus = 0.08D;

    @Config.Comment("Utility AI score for immediate hazards (lava, fire, explosives).")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterSurvivalHazardWeight = 1.00D;

    @Config.Comment("Utility AI score for low-health survival retreat.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterSurvivalLowHealthWeight = 0.90D;

    @Config.Comment("Utility AI score for reviving a downed squadmate.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterSurvivalReviveWeight = 0.84D;

    @Config.Comment("Utility AI score for reactive self-defense.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterSelfDefenseWeight = 0.78D;

    @Config.Comment("Utility AI base score for chest logistics.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterLogisticsBaseWeight = 0.45D;

    @Config.Comment("Utility AI extra score scaled by inventory occupancy for chest logistics.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterLogisticsOccupancyScale = 0.35D;

    @Config.Comment("Utility AI score for seeking nearby loot when no committed work is active.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterSeekLootIdleWeight = 0.65D;

    @Config.Comment("Utility AI score for seeking nearby loot while committed work is active.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterSeekLootCommittedWeight = 0.46D;

    @Config.Comment("Utility AI score for the active job when committed work is running.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterActiveJobCommittedWeight = 0.68D;

    @Config.Comment("Utility AI base score for the active job.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double arbiterActiveJobBaseWeight = 0.55D;

    @Config.Comment("Last Automata version for which the main-menu in-development notice was dismissed. Clear to show it again.")
    public static String dismissedDevNoticeVersion = "";

    @Config.Comment("Minimum vertical clearance margin above 1.0 block under feet before placing a pillar block.")
    @Config.RangeDouble(min = 0.0D, max = 0.25D)
    public static double pillarClearanceEpsilon = 0.005D;

    @Config.Comment("Maximum horizontal center offset allowed before jumping to pillar up.")
    @Config.RangeDouble(min = 0.05D, max = 0.45D)
    public static double pillarCenterTolerance = 0.24D;

    @Config.Comment("Maximum angular aim error in degrees allowed when placing a construction block.")
    @Config.RangeDouble(min = 5.0D, max = 60.0D)
    public static double constructionAimToleranceDeg = 25.0D;

    @Config.Comment("Cooldown in ticks after successfully placing a construction block.")
    @Config.RangeInt(min = 1, max = 20)
    public static int constructionPlaceCooldownTicks = 2;

    @Config.Comment("Maximum consecutive failed placement attempts on a cell before blocking it and replanning.")
    @Config.RangeInt(min = 2, max = 30)
    public static int constructionMaxRetries = 6;

    @Config.Comment("Minimum scaffold block reserve logistics tries to maintain when scaffolding is enabled.")
    @Config.RangeInt(min = 4, max = 128)
    public static int scaffoldMinReserve = 16;

    @Config.Comment("Target scaffold block count pulled during logistics restock.")
    @Config.RangeInt(min = 8, max = 256)
    public static int scaffoldRestockTarget = 48;

    @Config.Comment("Horizontal radius in blocks claimed around an active builder so other automata yield space.")
    @Config.RangeDouble(min = 1.0D, max = 6.0D)
    public static double constructionClaimRadius = 2.6D;

    @Config.Comment("Duration in ticks of an active construction space claim before expiring.")
    @Config.RangeInt(min = 5, max = 100)
    public static int constructionClaimTtlTicks = 20;

    @Config.Comment("Horizontal edge distance in blocks from the standing support edge at which bridge sneaking begins.")
    @Config.RangeDouble(min = 0.05D, max = 0.65D)
    public static double bridgeEdgeSneakMargin = 0.42D;

    @Config.Comment("Number of bridge blocks placed in solo travel before reclaiming older blocks behind.")
    @Config.RangeInt(min = 2, max = 16)
    public static int scaffoldReclaimBatchSize = 3;

    @Config.Comment("Maximum vertical drop below the bridge surface for dropped scaffold items to still be reclaimed.")
    @Config.RangeDouble(min = 0.25D, max = 3.0D)
    public static double scaffoldReclaimMaxItemDrop = 1.25D;

    @Config.Comment("Enable automatic context-aware scaffold reclamation (solo bridges and tree pillars).")
    public static boolean enableScaffoldReclaim = true;

    @Config.Comment("Score margin another squadmate must beat the current builder by before taking over.")
    @Config.RangeDouble(min = 1.0D, max = 100.0D)
    public static double builderSwitchMargin = 6.0D;

    @Config.Comment("Ticks before an inactive or stalled builder election expires.")
    @Config.RangeInt(min = 20, max = 600)
    public static int builderTimeoutTicks = 100;

    @Config.Comment("Cooldown in ticks between follower replans when no builder is available for a frontier.")
    @Config.RangeInt(min = 10, max = 200)
    public static int builderUnavailableReplanCooldownTicks = 40;

    @Config.Comment("Builder election weight per scaffold block in inventory.")
    @Config.RangeDouble(min = 0.0D, max = 10.0D)
    public static double builderWeightBlocks = 1.0D;

    @Config.Comment("Builder election bonus when the candidate is idle or following rather than committed to work.")
    @Config.RangeDouble(min = 0.0D, max = 100.0D)
    public static double builderWeightAvailability = 15.0D;

    @Config.Comment("Builder election penalty per block of distance to the construction frontier.")
    @Config.RangeDouble(min = 0.0D, max = 10.0D)
    public static double builderWeightDistance = 1.2D;

    @Config.Comment("Builder election penalty when the candidate is in combat or low on food/health.")
    @Config.RangeDouble(min = 0.0D, max = 100.0D)
    public static double builderWeightCombatPenalty = 30.0D;

    @Config.Comment("TTL in ticks for cached natural route viability verdicts per region pair.")
    @Config.RangeInt(min = 5, max = 200)
    public static int routeViabilityCacheTtlTicks = 40;

    @Config.Comment("Interval in ticks to recheck if a natural route became available while building.")
    @Config.RangeInt(min = 10, max = 200)
    public static int routeViabilityRecheckTicks = 30;

    @Config.Comment("Horizontal block padding around active squad routes protected from breaking or reclamation.")
    @Config.RangeInt(min = 0, max = 3)
    public static int routeCriticalPadding = 1;

    @Config.Comment("Minimum number of nearby followers for preferring stairs or platform pillars over bare pillars.")
    @Config.RangeInt(min = 1, max = 8)
    public static int stairMinFollowers = 1;

    @Config.Comment("Vertical block interval between spiral support platforms on a shared pillar.")
    @Config.RangeInt(min = 1, max = 4)
    public static int platformPillarInterval = 2;

    @Config.Comment("Maximum lateral offset in blocks from the jump centerline before parkour takeoff.")
    @Config.RangeDouble(min = 0.08D, max = 0.55D)
    public static double parkourLateralTolerance = 0.28D;

    @Config.Comment("Maximum failed attempts on the same parkour jump before penalizing it and replanning.")
    @Config.RangeInt(min = 1, max = 6)
    public static int parkourMaxAttempts = 2;

    @Config.Comment("Cooldown in ticks after a failed parkour attempt before retrying.")
    @Config.RangeInt(min = 5, max = 120)
    public static int parkourRetryCooldownTicks = 25;

    @Config.Comment("Safety margin subtracted from theoretical max parkour jump reach.")
    @Config.RangeDouble(min = 0.0D, max = 0.6D)
    public static double parkourSafetyMargin = 0.15D;

    @Config.Comment("Parkour risk score weight for drop height below the jump gap.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double riskWeightFallHeight = 0.18D;

    @Config.Comment("Parkour risk score weight when lava or hazards lie beneath the jump or landing.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double riskWeightHazard = 0.45D;

    @Config.Comment("Parkour risk score weight when hostile enemies are nearby.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double riskWeightEnemies = 0.25D;

    @Config.Comment("Parkour risk score weight based on available scaffold blocks in inventory.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double riskWeightInventory = 0.12D;

    @Config.Comment("Parkour risk score weight when running a high-priority or fragile job.")
    @Config.RangeDouble(min = 0.0D, max = 2.0D)
    public static double riskWeightJobCritical = 0.20D;

    @Config.Comment("Maximum acceptable parkour risk score before preferring safe terrain modification.")
    @Config.RangeDouble(min = 0.1D, max = 2.0D)
    public static double parkourRiskThreshold = 0.65D;

    @Config.Comment("Minimum forward headway distance in blocks kept behind an allied bot moving along the same lane.")
    @Config.RangeDouble(min = 0.5D, max = 4.0D)
    public static double allyHeadwayDistance = 1.45D;

    @Config.Comment("Personal space radius in blocks below which overlapping allied bots actively back off along safe ground.")
    @Config.RangeDouble(min = 0.4D, max = 2.5D)
    public static double allyPersonalSpaceRadius = 0.85D;

    @Config.Comment("Clearance distance in blocks followers maintain behind an active squad builder.")
    @Config.RangeDouble(min = 1.2D, max = 6.0D)
    public static double builderFollowDistance = 2.5D;

    @Config.Comment("Horizontal spread radius in blocks used to assign distinct standing slots around shared destinations.")
    @Config.RangeDouble(min = 0.0D, max = 5.0D)
    public static double goalSlotSpreadRadius = 1.8D;

    @Config.Comment("Maximum vertical drop in blocks when projecting an airborne escort target onto solid ground.")
    @Config.RangeInt(min = 4, max = 64)
    public static int escortGroundProjectionMaxDrop = 32;

    @Config.Comment("Minimum A* cost floor for any scaffold placement so bots prefer natural detours over unnecessary building.")
    @Config.RangeDouble(min = 2.5D, max = 40.0D)
    public static double minScaffoldCost = 6.5D;

    @Config.Comment("Maximum ticks a bot yields for spacing before requesting a detour repath.")
    @Config.RangeInt(min = 5, max = 120)
    public static int maxSpacingYieldTicks = 16;

    @Config.Comment("Pure Pursuit lookahead distance in blocks along the active ground path for smooth human-like steering.")
    @Config.RangeDouble(min = 0.8D, max = 3.5D)
    public static double groundLookaheadDistance = 1.65D;

    @Config.Comment("Maximum yaw error in degrees on an exposed ledge before braking briefly to turn.")
    @Config.RangeDouble(min = 20.0D, max = 90.0D)
    public static double exposedLedgeTurnBrakeDeg = 55.0D;

    @Config.Comment("Maximum vertical Y difference in blocks for squadmates to trigger headway spacing or lateral yield.")
    @Config.RangeDouble(min = 0.4D, max = 2.5D)
    public static double spacingVerticalBand = 0.85D;

    @Config.Comment("Weight of the tangential sidestep vector relative to the forward path vector when smoothly passing a squadmate.")
    @Config.RangeDouble(min = 0.2D, max = 2.0D)
    public static double spacingTangentWeight = 0.85D;

    @Config.Comment("Minimum horizontal side length in blocks required per sub-sector when partitioning a shared work zone across squadmates.")
    @Config.RangeInt(min = 2, max = 32)
    public static int squadSectorMinSpan = 4;

    @Config.Comment("Sticky lease duration in ticks for squad sector membership in SquadBlackboard.")
    @Config.RangeInt(min = 20, max = 600)
    public static int squadSectorLeaseTicks = 120;

    @Config.Comment("Distance advantage in blocks required for a closer bot to take over an idle block reservation.")
    @Config.RangeDouble(min = 1.0D, max = 12.0D)
    public static double reservationTakeoverAdvantageBlocks = 3.5D;

    @Config.Comment("Minimum holder distance in blocks above which an in-reach bot with clear line of sight can immediately take over an idle reservation.")
    @Config.RangeDouble(min = 2.0D, max = 24.0D)
    public static double reservationTakeoverFarHolderDistBlocks = 5.0D;

    @Config.Comment("Reservation TTL in ticks while a bot is walking toward a target block.")
    @Config.RangeInt(min = 15, max = 200)
    public static int approachReservationTtlTicks = 50;

    @Config.Comment("Reservation TTL in ticks while a bot is actively breaking a target block.")
    @Config.RangeInt(min = 20, max = 300)
    public static int activeBreakReservationTtlTicks = 80;

    @Config.Comment("Minimum ticks between redundant self-reservation refreshes when the bot has barely moved.")
    @Config.RangeInt(min = 1, max = 40)
    public static int reservationRefreshIntervalTicks = 8;

    @Config.Comment("Upward delta-Y squared weight when scoring excavation candidates above the bot.")
    @Config.RangeDouble(min = 1.0D, max = 20.0D)
    public static double excavationUpwardCostWeight = 4.5D;

    @Config.Comment("Downward delta-Y squared weight when scoring excavation candidates below the bot.")
    @Config.RangeDouble(min = 0.5D, max = 10.0D)
    public static double excavationDownwardCostWeight = 1.5D;

    @Config.Comment("Score penalty applied to blocks directly supporting an allied automaton's feet.")
    @Config.RangeDouble(min = 50.0D, max = 2000.0D)
    public static double allyUnderFeetPenalty = 450.0D;

    @Config.Comment("Distance in blocks beyond which a Guard bot commits to catching up to its owner or fallback anchor.")
    @Config.RangeDouble(min = 4.0D, max = 48.0D)
    public static double guardOwnerCommitDistBlocks = 12.0D;

    @Config.Comment("Maximum ticks a stair builder waits while allies clear the step block before aborting.")
    @Config.RangeInt(min = 6, max = 80)
    public static int stairEntityWaitTicks = 28;

    @Config.Comment("Lookahead steps used by PathStitcher to rejoin an active path around a newly blocked horizon cell.")
    @Config.RangeInt(min = 4, max = 14)
    public static int pathStitchLookaheadSteps = 6;

    @Config.Comment("Fallback ore IDs (modid:block or modid:block@meta) for modded ores not detected automatically via OreDictionary. If you need to add an ore here, please report it so generic detection can be improved.")
    public static String[] extraModdedOres = {};

    private static volatile String[] cachedBlacklistArray;
    private static volatile Set<ResourceLocation> cachedBlacklistIds = new HashSet<>();
    private static final ConcurrentHashMap<Block, Boolean> CACHED_BLOCK_BLACKLIST = new ConcurrentHashMap<>();

    private AutomataConfig() {}

    public static boolean isBlockBlacklisted(@Nullable Block block) {
        if (block == null) {
            return false;
        }
        String[] current = blockBlacklist;
        if (current == null || current.length == 0) {
            return false;
        }
        if (current != cachedBlacklistArray) {
            syncBlacklistCaches(current);
        }
        Boolean cached = CACHED_BLOCK_BLACKLIST.get(block);
        if (cached != null) {
            return cached;
        }
        boolean blacklisted = isBlockIdBlacklisted(block.getRegistryName());
        CACHED_BLOCK_BLACKLIST.put(block, blacklisted);
        return blacklisted;
    }

    public static boolean isBlockIdBlacklisted(@Nullable ResourceLocation id) {
        if (id == null) {
            return false;
        }
        String[] current = blockBlacklist;
        if (current == null || current.length == 0) {
            return false;
        }
        if (current != cachedBlacklistArray) {
            syncBlacklistCaches(current);
        }
        return cachedBlacklistIds.contains(id);
    }

    private static synchronized void syncBlacklistCaches(String[] current) {
        if (current == cachedBlacklistArray) {
            return;
        }
        Set<ResourceLocation> next = new HashSet<>(current.length * 2);
        for (String entry : current) {
            if (entry != null) {
                String trimmed = entry.trim();
                if (!trimmed.isEmpty()) {
                    next.add(new ResourceLocation(trimmed));
                }
            }
        }
        cachedBlacklistIds = next;
        CACHED_BLOCK_BLACKLIST.clear();
        cachedBlacklistArray = current;
    }

    @SubscribeEvent
    public static void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (AutomataMod.MOD_ID.equals(event.getModID())) {
            ConfigManager.sync(AutomataMod.MOD_ID, Config.Type.INSTANCE);
            cachedBlacklistArray = null;
            CACHED_BLOCK_BLACKLIST.clear();
            com.x4yi.automata.compat.SrpCompat.syncConfig();
            com.x4yi.automata.ai.jobs.ModdedOreCatalog.clearCache();
            com.x4yi.automata.navigation.PathfindingExecutor.refreshPoolIfNeeded();
        }
    }
}

