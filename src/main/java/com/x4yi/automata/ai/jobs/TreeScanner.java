package com.x4yi.automata.ai.jobs;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.block.BlockLog;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.oredict.OreDictionary;

import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.coordination.SquadBlackboard;
import com.x4yi.automata.coordination.SquadSectorAllocator;
import com.x4yi.automata.entity.EntityAutomaton;

final class TreeScanner {

    private static final int MAX_CACHE_ENTRIES = 1024;
    private static final int MIN_SCAN_BUDGET = 256;
    private static final int WORLD_MIN_SCAN_Y = 1;
    private static final int WORLD_MAX_SCAN_Y = 254;
    private static final int DEFAULT_DOWN_RANGE = 6;
    private static final int DEFAULT_UP_RANGE = 18;
    private static final double IMMEDIATE_TREE_SCORE = 36.0D;
    private static final double OUTSIDE_SECTOR_PENALTY = 128.0D;
    private static final Map<IBlockState, Boolean> LOG_STATE_CACHE = new ConcurrentHashMap<>();

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private int minX;
    private int maxX;
    private int minY;
    private int maxY;
    private int minZ;
    private int maxZ;
    private int curX;
    private int curY;
    private int curZ;
    private boolean scanning;
    @Nullable
    private TreePlan bestPlan;
    private double bestScore = Double.MAX_VALUE;

    void reset() {
        scanning = false;
        bestPlan = null;
        bestScore = Double.MAX_VALUE;
    }

    boolean isScanning() {
        return scanning;
    }

    @Nullable
    TreePlan stepScanForTree(
            WorldServer world,
            EntityAutomaton bot,
            AreaBlacklistTracker blacklist,
            @Nullable BlockPos pos1,
            @Nullable BlockPos pos2,
            int radius,
            long now) {
        return stepScanForTree(world, bot, blacklist, pos1, pos2, null, null, radius, now);
    }

    @Nullable
    TreePlan stepScanForTree(
            WorldServer world,
            EntityAutomaton bot,
            AreaBlacklistTracker blacklist,
            @Nullable BlockPos pos1,
            @Nullable BlockPos pos2,
            @Nullable SquadSectorAllocator.SectorBounds preferredSector,
            @Nullable SquadBlackboard blackboard,
            int radius,
            long now) {
        if (!scanning) {
            beginScan(bot.getPosition(), pos1, pos2, radius);
        }
        int budget = Math.max(MIN_SCAN_BUDGET, AutomataConfig.workScanBudgetPerTick);
        int scanned = 0;
        while (scanned < budget && curX <= maxX) {
            cursor.setPos(curX, curY, curZ);
            scanned++;
            if (world.isBlockLoaded(cursor)) {
                IBlockState state = world.getBlockState(cursor);
                if (isLogBlock(world, cursor, state)
                        && !blacklist.isBlacklisted(cursor, now)
                        && ClaimProtectionCompat.canModifyBlock(world, bot, cursor)) {
                    BlockPos below = cursor.down();
                    if (world.isBlockLoaded(below)
                            && !isLogBlock(world, below, world.getBlockState(below))) {
                        TreePlan plan = NaturalTreeClassifier.classifyAndBuildPlan(world, bot, cursor, pos1, pos2);
                        if (plan != null && !blacklist.isBlacklisted(plan.getBaseAnchor(), now)) {
                            BlockPos anchor = plan.getBaseAnchor();
                            if (blackboard != null
                                    && blackboard.isReservedByOther(
                                            bot.getEntityId(), anchor, bot.getDistanceSqToCenter(anchor), false, now)) {
                                advanceCursor();
                                continue;
                            }
                            double score = TargetScorer.score(world, bot, anchor);
                            if (preferredSector != null && !preferredSector.contains(anchor.getX(), anchor.getZ())) {
                                score += OUTSIDE_SECTOR_PENALTY;
                            }
                            if (score < bestScore) {
                                bestScore = score;
                                bestPlan = plan;
                                if (score <= IMMEDIATE_TREE_SCORE) {
                                    return finishScan();
                                }
                            }
                        }
                    }
                }
            }
            advanceCursor();
        }
        if (curX > maxX) {
            return finishScan();
        }
        return null;
    }

    private void beginScan(BlockPos origin, @Nullable BlockPos pos1, @Nullable BlockPos pos2, int radius) {
        if (pos1 != null && pos2 != null) {
            minX = Math.min(pos1.getX(), pos2.getX());
            maxX = Math.max(pos1.getX(), pos2.getX());
            minY = Math.max(WORLD_MIN_SCAN_Y, Math.min(pos1.getY(), pos2.getY()) - 1);
            maxY = Math.min(WORLD_MAX_SCAN_Y, Math.max(pos1.getY(), pos2.getY()) + DEFAULT_UP_RANGE);
            minZ = Math.min(pos1.getZ(), pos2.getZ());
            maxZ = Math.max(pos1.getZ(), pos2.getZ());
        } else {
            minX = origin.getX() - radius;
            maxX = origin.getX() + radius;
            minY = Math.max(WORLD_MIN_SCAN_Y, origin.getY() - DEFAULT_DOWN_RANGE);
            maxY = Math.min(WORLD_MAX_SCAN_Y, origin.getY() + DEFAULT_UP_RANGE);
            minZ = origin.getZ() - radius;
            maxZ = origin.getZ() + radius;
        }
        curX = minX;
        curZ = minZ;
        curY = minY;
        bestPlan = null;
        bestScore = Double.MAX_VALUE;
        scanning = true;
    }

    private void advanceCursor() {
        curY++;
        if (curY > maxY) {
            curY = minY;
            curZ++;
            if (curZ > maxZ) {
                curZ = minZ;
                curX++;
            }
        }
    }

    @Nullable
    private TreePlan finishScan() {
        TreePlan result = bestPlan;
        scanning = false;
        bestPlan = null;
        bestScore = Double.MAX_VALUE;
        return result;
    }

    static boolean isLogBlock(WorldServer world, BlockPos pos, IBlockState state) {
        Block block = state.getBlock();
        if (block instanceof BlockLog || block.isWood(world, pos)) {
            return true;
        }
        Boolean cached = LOG_STATE_CACHE.get(state);
        if (cached != null) {
            return cached;
        }
        boolean matched = matchesLogOreDict(block, block.getMetaFromState(state))
                || matchesLogOreDict(block, 0);
        if (LOG_STATE_CACHE.size() < MAX_CACHE_ENTRIES) {
            LOG_STATE_CACHE.putIfAbsent(state, matched);
        }
        return matched;
    }

    private static boolean matchesLogOreDict(Block block, int meta) {
        Item item = Item.getItemFromBlock(block);
        if (item == Items.AIR) {
            return false;
        }
        ItemStack stack = new ItemStack(item, 1, meta);
        if (stack.isEmpty()) {
            return false;
        }
        int logId = OreDictionary.getOreID("logWood");
        for (int id : OreDictionary.getOreIDs(stack)) {
            if (id == logId) {
                return true;
            }
        }
        return false;
    }

    static boolean isLeafBlock(WorldServer world, BlockPos pos, IBlockState state) {
        return state.getMaterial() == Material.LEAVES || state.getBlock().isLeaves(state, world, pos);
    }

    @Nullable
    static BlockPos findObstructingLeaf3D(WorldServer world, EntityAutomaton bot, BlockPos target) {
        BlockPos feet = bot.getPosition();
        int stepX = Integer.compare(target.getX(), feet.getX());
        int stepZ = Integer.compare(target.getZ(), feet.getZ());
        for (int dy = 0; dy <= 2; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0 && dy < 2) {
                        continue;
                    }
                    if (stepX != 0 && dx == -stepX && stepZ != 0 && dz == -stepZ) {
                        continue;
                    }
                    BlockPos check = feet.add(dx, dy, dz);
                    if (world.isBlockLoaded(check)
                            && ClaimProtectionCompat.canModifyBlock(world, bot, check)
                            && isLeafBlock(world, check, world.getBlockState(check))) {
                        return check;
                    }
                }
            }
        }
        return null;
    }

    static boolean isWithinHorizontalBounds(BlockPos pos, BlockPos pos1, BlockPos pos2) {
        int bx1 = Math.min(pos1.getX(), pos2.getX());
        int bx2 = Math.max(pos1.getX(), pos2.getX());
        int bz1 = Math.min(pos1.getZ(), pos2.getZ());
        int bz2 = Math.max(pos1.getZ(), pos2.getZ());
        return pos.getX() >= bx1 && pos.getX() <= bx2 && pos.getZ() >= bz1 && pos.getZ() <= bz2;
    }

    static boolean isWithinBounds(BlockPos pos, BlockPos pos1, BlockPos pos2) {
        int bx1 = Math.min(pos1.getX(), pos2.getX());
        int bx2 = Math.max(pos1.getX(), pos2.getX());
        int by1 = Math.min(pos1.getY(), pos2.getY());
        int by2 = Math.max(pos1.getY(), pos2.getY());
        int bz1 = Math.min(pos1.getZ(), pos2.getZ());
        int bz2 = Math.max(pos1.getZ(), pos2.getZ());
        return pos.getX() >= bx1 && pos.getX() <= bx2
                && pos.getY() >= by1 && pos.getY() <= by2
                && pos.getZ() >= bz1 && pos.getZ() <= bz2;
    }
}
