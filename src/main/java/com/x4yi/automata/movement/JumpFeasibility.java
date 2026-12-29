package com.x4yi.automata.movement;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import com.x4yi.automata.config.AutomataConfig;

public final class JumpFeasibility {

    private JumpFeasibility() {}

    public static double maxReachForDy(int dy, boolean hasRunup) {
        double margin = Math.max(0.0D, AutomataConfig.parkourSafetyMargin);
        double base;
        if (dy >= 1) {
            base = hasRunup ? 3.25D : 2.25D;
        } else if (dy == 0) {
            base = hasRunup ? 4.35D : 3.25D;
        } else {
            base = hasRunup ? 5.25D : 3.35D;
        }
        return Math.max(1.2D, base - margin);
    }

    public static boolean isJumpFeasible(double horizDist, int dy, boolean hasRunup) {
        if (dy > 1) {
            return false;
        }
        return horizDist <= maxReachForDy(dy, hasRunup);
    }

    public static double requiredTakeoffSpeed(double horizDist, double dy) {
        double base;
        if (horizDist >= 3.2D) {
            base = 0.20D;
        } else if (horizDist >= 2.2D) {
            base = 0.14D;
        } else {
            base = 0.08D;
        }
        if (dy > 0.25D) {
            base += 0.02D;
        }
        return base;
    }

    public static double computeLateralError(
            double botX,
            double botZ,
            double fromX,
            double fromZ,
            double toX,
            double toZ) {
        double vx = toX - fromX;
        double vz = toZ - fromZ;
        double len = Math.hypot(vx, vz);
        if (len < 0.001D) {
            return 0.0D;
        }
        double relX = botX - fromX;
        double relZ = botZ - fromZ;
        double cross = Math.abs(relX * vz - relZ * vx);
        return cross / len;
    }

    public static boolean isLandingValid(World world, int stepX, int stepY, int stepZ) {
        if (world == null || stepY <= 0 || stepY >= 255) {
            return false;
        }
        BlockPos landPos = new BlockPos(stepX, stepY, stepZ);
        if (!CellClassifier.isSolidSupport(world, landPos.down())) {
            return false;
        }
        return CellClassifier.isPassable(world, landPos)
                && CellClassifier.isPassable(world, landPos.up());
    }

    public static boolean isNearForwardEdge(double posX, double posZ, double dx, double dz, double threshold) {
        double len = Math.hypot(dx, dz);
        if (len < 0.001D) {
            return false;
        }
        double relX = posX - (Math.floor(posX) + 0.5D);
        double relZ = posZ - (Math.floor(posZ) + 0.5D);
        double forwardProgress = relX * (dx / len) + relZ * (dz / len);
        return forwardProgress >= threshold;
    }

    public static boolean isAtTakeoffEdge(
            com.x4yi.automata.entity.EntityAutomaton bot,
            double dx,
            double dz,
            double edgeProgressThreshold) {
        double len = Math.hypot(dx, dz);
        if (len < 0.001D) {
            return false;
        }
        double dirX = dx / len;
        double dirZ = dz / len;
        int botX = net.minecraft.util.math.MathHelper.floor(bot.posX);
        int feetY = net.minecraft.util.math.MathHelper.floor(bot.posY + 0.1D);
        int botZ = net.minecraft.util.math.MathHelper.floor(bot.posZ);
        BlockPos feetPos = new BlockPos(botX, feetY, botZ);
        int supportY = CellClassifier.isSolidSupport(bot.world, feetPos) ? feetY : feetY - 1;
        BlockPos currentUnder = new BlockPos(botX, supportY, botZ);
        if (!CellClassifier.isSolidSupport(bot.world, currentUnder)) {
            return true;
        }
        if (!isNearForwardEdge(bot.posX, bot.posZ, dx, dz, edgeProgressThreshold)) {
            return false;
        }
        BlockPos aheadEdge = new BlockPos(
                net.minecraft.util.math.MathHelper.floor(bot.posX + dirX * 0.55D),
                supportY,
                net.minecraft.util.math.MathHelper.floor(bot.posZ + dirZ * 0.55D));
        BlockPos furtherEdge = new BlockPos(
                net.minecraft.util.math.MathHelper.floor(bot.posX + dirX * 0.85D),
                supportY,
                net.minecraft.util.math.MathHelper.floor(bot.posZ + dirZ * 0.85D));
        return !CellClassifier.isSolidSupport(bot.world, aheadEdge)
                || !CellClassifier.isSolidSupport(bot.world, furtherEdge);
    }
}
