package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.compat.AquaAcrobaticsCompat;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;

final class AirEscapeFinder {

    private static final int AIR_BFS_MAX_VISITED = 512;
    private static final long AIR_ESCAPE_CACHE_TICKS = 15L;
    private static final int MAX_BUILD_Y = 254;
    private static final int MIN_WORLD_Y = 1;
    private static final int[][] BFS_DIRS = {
        {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}
    };

    private AirEscapeFinder() {}

    @Nullable
    static BlockPos findNearestAirOrBubbleSpot(EntityAutomaton bot, int radiusXZ, int radiusY) {
        if (bot == null || bot.world == null) {
            return null;
        }
        long now = bot.world.getTotalWorldTime();
        BlockPos cached = bot.getCachedAirEscapeSpot(now, AIR_ESCAPE_CACHE_TICKS);
        if (cached != null) {
            return cached;
        }
        BlockPos found = findReachableAirOrBubbleBfs(bot.world, bot.getPosition(), radiusXZ, radiusY);
        bot.cacheAirEscapeSpot(found, now);
        return found;
    }

    @Nullable
    private static BlockPos findReachableAirOrBubbleBfs(World world, BlockPos origin, int radiusXZ, int radiusY) {
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(128);
        LongOpenHashSet visited = new LongOpenHashSet(256);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        long startKey = PackedPos.pack(ox, oy, oz);
        queue.enqueue(startKey);
        visited.add(startKey);
        int expanded = 0;

        while (!queue.isEmpty() && expanded < AIR_BFS_MAX_VISITED) {
            long packed = queue.dequeueLong();
            expanded++;
            int cx = PackedPos.unpackX(packed);
            int cy = PackedPos.unpackY(packed);
            int cz = PackedPos.unpackZ(packed);

            for (int[] dir : BFS_DIRS) {
                int nx = cx + dir[0];
                int ny = cy + dir[1];
                int nz = cz + dir[2];
                if (ny < MIN_WORLD_Y || ny > MAX_BUILD_Y
                        || Math.abs(nx - ox) > radiusXZ
                        || Math.abs(nz - oz) > radiusXZ
                        || ny < oy - 2
                        || ny > oy + radiusY) {
                    continue;
                }
                long nKey = PackedPos.pack(nx, ny, nz);
                if (!visited.add(nKey)) {
                    continue;
                }
                cursor.setPos(nx, ny, nz);
                if (!world.isBlockLoaded(cursor)) {
                    continue;
                }
                IBlockState state = world.getBlockState(cursor);
                if (AquaAcrobaticsCompat.isUpwardBubbleColumn(state)) {
                    return new BlockPos(nx, ny, nz);
                }
                if (state.getMaterial() == Material.AIR) {
                    cursor.setPos(nx, Math.min(MAX_BUILD_Y, ny + 1), nz);
                    if (!world.getBlockState(cursor).getMaterial().blocksMovement()) {
                        return new BlockPos(nx, ny, nz);
                    }
                    continue;
                }
                if (AquaAcrobaticsCompat.isSwimmableWater(state) || !state.getMaterial().blocksMovement()) {
                    if (state.getMaterial() != Material.LAVA && state.getMaterial() != Material.FIRE) {
                        queue.enqueue(nKey);
                    }
                }
            }
        }
        return null;
    }
}
