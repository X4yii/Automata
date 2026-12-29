package com.x4yi.automata.movement;

import javax.annotation.Nullable;

import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import com.x4yi.automata.compat.AquaAcrobaticsCompat;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.navigation.PackedPos;
import com.x4yi.automata.navigation.PathNodeAction;
import com.x4yi.automata.navigation.PathResult;

final class PathHorizonChecker {

    private static final int BLOCKED_THRESHOLD = 2;
    private static final double FLY_MIDPOINT_CHECK_SQ = 9.0D;

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private int blockedCount;
    private long lastBlockedPacked = Long.MIN_VALUE;

    void reset() {
        blockedCount = 0;
        lastBlockedPacked = Long.MIN_VALUE;
    }

    long getLastBlockedPacked() {
        return lastBlockedPacked;
    }

    boolean isBlocked(
            PathResult activePath,
            int currentStepIndex,
            World world,
            @Nullable EntityAutomaton bot,
            int lookahead,
            long targetPacked) {
        if (activePath == null || world == null) {
            return false;
        }
        int end = Math.min(activePath.length(), currentStepIndex + lookahead);
        boolean blocked = false;
        long blockedPacked = targetPacked;
        for (int i = currentStepIndex; i < end; i++) {
            byte act = activePath.getAction(i);
            boolean checkWalk = act == PathNodeAction.WALK
                    || act == PathNodeAction.JUMP
                    || act == PathNodeAction.SPRINT_JUMP
                    || act == PathNodeAction.FALL;
            boolean checkFly = act == PathNodeAction.FLY;
            boolean checkGlide = act == PathNodeAction.GLIDE_DOWN;
            if (!checkWalk && !checkFly && !checkGlide) {
                continue;
            }
            long packed = activePath.getStep(i);
            int fx = PackedPos.unpackX(packed);
            int fy = PackedPos.unpackY(packed);
            int fz = PackedPos.unpackZ(packed);
            cursor.setPos(fx, fy, fz);
            if (!world.isBlockLoaded(cursor)) {
                continue;
            }
            if (checkWalk) {
                boolean feetWaterSwim = AquaAcrobaticsCompat.isLoaded()
                        && AquaAcrobaticsCompat.isSwimmableWater(world.getBlockState(cursor));
                if (!isPassableOrOpenable(world, cursor)) {
                    blocked = true;
                    blockedPacked = packed;
                    break;
                }
                if (!feetWaterSwim) {
                    cursor.setPos(fx, fy + 1, fz);
                    if (!isPassableOrOpenable(world, cursor)) {
                        blocked = true;
                        blockedPacked = packed;
                        break;
                    }
                }
            } else {
                if (!isAirFlightColumn(world, fx, fy, fz, checkFly)) {
                    blocked = true;
                    blockedPacked = packed;
                    break;
                }
                if (checkFly && bot != null && i == currentStepIndex) {
                    double dx = (fx + 0.5D) - bot.posX;
                    double dy = fy - bot.posY;
                    double dz = (fz + 0.5D) - bot.posZ;
                    if (dx * dx + dy * dy + dz * dz > FLY_MIDPOINT_CHECK_SQ) {
                        int mx = MathHelper.floor(bot.posX + dx * 0.5D);
                        int my = MathHelper.floor(bot.posY + dy * 0.5D);
                        int mz = MathHelper.floor(bot.posZ + dz * 0.5D);
                        if (!isAirFlightColumn(world, mx, my, mz, true)) {
                            blocked = true;
                            blockedPacked = PackedPos.pack(mx, my, mz);
                            break;
                        }
                    }
                }
            }
        }
        if (!blocked) {
            blockedCount = 0;
            return false;
        }
        if (++blockedCount >= BLOCKED_THRESHOLD) {
            lastBlockedPacked = blockedPacked;
            blockedCount = 0;
            return true;
        }
        return false;
    }

    private boolean isAirFlightColumn(World world, int x, int y, int z, boolean threeTall) {
        cursor.setPos(x, y, z);
        if (!world.isBlockLoaded(cursor)) {
            return true;
        }
        if (!CellClassifier.isAir(world, cursor)) {
            return false;
        }
        cursor.setPos(x, y + 1, z);
        if (!CellClassifier.isAir(world, cursor)) {
            return false;
        }
        if (threeTall) {
            cursor.setPos(x, y + 2, z);
            if (!CellClassifier.isAir(world, cursor)) {
                return false;
            }
        }
        return true;
    }

    static boolean isPassableOrOpenable(World world, BlockPos pos) {
        if (CellClassifier.isPassable(world, pos)) {
            return true;
        }
        IBlockState state = world.getBlockState(pos);
        return (state.getBlock() instanceof BlockDoor || state.getBlock() instanceof BlockFenceGate)
                && state.getMaterial() != Material.IRON;
    }
}
