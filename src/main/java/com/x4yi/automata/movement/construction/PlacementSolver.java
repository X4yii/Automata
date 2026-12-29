package com.x4yi.automata.movement.construction;

import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.compat.ClaimProtectionCompat;
import com.x4yi.automata.config.AutomataConfig;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;

public final class PlacementSolver {

    public static final double MAX_PLACE_REACH = 4.5D;
    public static final double MAX_PLACE_REACH_SQ = MAX_PLACE_REACH * MAX_PLACE_REACH;

    private static final EnumFacing[] BRIDGE_FACE_ORDER = {
            EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.EAST, EnumFacing.WEST, EnumFacing.DOWN
    };
    private static final EnumFacing[] PILLAR_FACE_ORDER = {
            EnumFacing.DOWN, EnumFacing.NORTH, EnumFacing.SOUTH, EnumFacing.EAST, EnumFacing.WEST
    };

    private PlacementSolver() {}

    public record PlacementPlan(
            BlockPos supportNeighbor,
            EnumFacing clickFace,
            Vec3d hitVec,
            float hitX,
            float hitY,
            float hitZ) {}

    public record SolveResult(PlaceFailReason failReason, @Nullable PlacementPlan plan) {
        public boolean isOk() {
            return failReason == PlaceFailReason.NONE && plan != null;
        }
    }

    public static double computeFootprintClearanceBelow(World world, AxisAlignedBB botBox, double maxProbeDepth) {
        double depth = Math.max(0.25D, maxProbeDepth);
        AxisAlignedBB probe = new AxisAlignedBB(
                botBox.minX + 0.01D,
                botBox.minY - depth,
                botBox.minZ + 0.01D,
                botBox.maxX - 0.01D,
                botBox.minY + 0.01D,
                botBox.maxZ - 0.01D);
        List<AxisAlignedBB> boxes = world.getCollisionBoxes(null, probe);
        double highestSurfaceY = botBox.minY - depth;
        for (int i = 0; i < boxes.size(); i++) {
            AxisAlignedBB box = boxes.get(i);
            if (box == null) {
                continue;
            }
            BlockPos boxPos = new BlockPos(
                    MathHelper.floor((box.minX + box.maxX) * 0.5D),
                    MathHelper.floor(box.minY),
                    MathHelper.floor((box.minZ + box.maxZ) * 0.5D));
            if (world.isBlockLoaded(boxPos) && !CellClassifier.isSolidSupport(world, boxPos)) {
                continue;
            }
            if (box.maxY <= botBox.minY + 0.002D && box.maxY > highestSurfaceY) {
                highestSurfaceY = box.maxY;
            }
        }
        return Math.max(0.0D, botBox.minY - highestSurfaceY);
    }

    public static double computeClearanceFromBoxes(double botMinY, List<AxisAlignedBB> boxes, double maxProbeDepth) {
        double highestSurfaceY = botMinY - maxProbeDepth;
        for (int i = 0; i < boxes.size(); i++) {
            AxisAlignedBB box = boxes.get(i);
            if (box == null) {
                continue;
            }
            if (box.maxY <= botMinY + 0.002D && box.maxY > highestSurfaceY) {
                highestSurfaceY = box.maxY;
            }
        }
        return Math.max(0.0D, botMinY - highestSurfaceY);
    }

    public static SolveResult solve(
            WorldServer world,
            EntityAutomaton bot,
            BlockPos targetPos,
            @Nullable BlockPos preferredSupport,
            @Nullable EnumFacing preferredClickFace,
            boolean bridgeMode,
            boolean lavaRescue) {
        if (!world.isBlockLoaded(targetPos)) {
            return new SolveResult(PlaceFailReason.UNLOADED, null);
        }
        IBlockState existing = world.getBlockState(targetPos);
        if (!world.isAirBlock(targetPos) && !existing.getBlock().isReplaceable(world, targetPos)) {
            return CellClassifier.isSolidSupport(world, targetPos)
                    ? new SolveResult(PlaceFailReason.NONE, null)
                    : new SolveResult(PlaceFailReason.NOT_SOLID_AFTER, null);
        }
        if (!ClaimProtectionCompat.canPlaceBlock(world, bot, targetPos, null)) {
            return new SolveResult(PlaceFailReason.CLAIM_DENIED, null);
        }
        AxisAlignedBB blockBox = new AxisAlignedBB(targetPos);
        List<EntityLivingBase> blockers = world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                blockBox,
                e -> e != null && e != bot && e.isEntityAlive());
        if (!blockers.isEmpty()) {
            return new SolveResult(PlaceFailReason.ENTITY_BLOCKING, null);
        }
        boolean selfIntersectAllowed = bot.isInWater() || lavaRescue;
        if (bot.getEntityBoundingBox().intersects(blockBox) && !selfIntersectAllowed) {
            return new SolveResult(PlaceFailReason.SELF_INTERSECT, null);
        }

        Vec3d eyes = new Vec3d(bot.posX, bot.posY + bot.getEyeHeight(), bot.posZ);
        if (preferredSupport != null && preferredClickFace != null
                && preferredSupport.offset(preferredClickFace).equals(targetPos)
                && CellClassifier.isSolidSupport(world, preferredSupport)) {
            SolveResult preferred = evaluateCandidate(world, eyes, preferredSupport, preferredClickFace, bridgeMode, lavaRescue);
            if (preferred.isOk()) {
                return preferred;
            }
        }

        EnumFacing[] faceOrder = bridgeMode ? BRIDGE_FACE_ORDER : PILLAR_FACE_ORDER;
        PlacementPlan bestPlan = null;
        double bestDistSq = Double.MAX_VALUE;
        boolean sawSupport = false;
        boolean sawInReach = false;
        for (EnumFacing facing : faceOrder) {
            BlockPos neighbor = targetPos.offset(facing);
            if (!CellClassifier.isSolidSupport(world, neighbor)) {
                continue;
            }
            sawSupport = true;
            EnumFacing clickFace = facing.getOpposite();
            SolveResult candidate = evaluateCandidate(world, eyes, neighbor, clickFace, bridgeMode, lavaRescue);
            if (candidate.isOk()) {
                double distSq = eyes.squareDistanceTo(candidate.plan().hitVec());
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    bestPlan = candidate.plan();
                }
            } else if (candidate.failReason() == PlaceFailReason.NO_LOS) {
                sawInReach = true;
            }
        }

        if (bestPlan != null) {
            return new SolveResult(PlaceFailReason.NONE, bestPlan);
        }
        if (!sawSupport) {
            return new SolveResult(PlaceFailReason.NO_SUPPORT_FACE, null);
        }
        return new SolveResult(sawInReach ? PlaceFailReason.NO_LOS : PlaceFailReason.OUT_OF_REACH, null);
    }

    private static SolveResult evaluateCandidate(
            WorldServer world,
            Vec3d eyes,
            BlockPos neighbor,
            EnumFacing clickFace,
            boolean bridgeMode,
            boolean lavaRescue) {
        float hitX = 0.5F + clickFace.getXOffset() * 0.5F;
        float hitY = 0.5F + clickFace.getYOffset() * 0.5F;
        float hitZ = 0.5F + clickFace.getZOffset() * 0.5F;
        Vec3d hitVec = new Vec3d(neighbor.getX() + hitX, neighbor.getY() + hitY, neighbor.getZ() + hitZ);
        double distSq = eyes.squareDistanceTo(hitVec);
        if (distSq > MAX_PLACE_REACH_SQ) {
            return new SolveResult(PlaceFailReason.OUT_OF_REACH, null);
        }
        if (!lavaRescue && !hasLineOfSightToFace(world, eyes, hitVec, neighbor, clickFace, bridgeMode)) {
            return new SolveResult(PlaceFailReason.NO_LOS, null);
        }
        return new SolveResult(
                PlaceFailReason.NONE,
                new PlacementPlan(neighbor, clickFace, hitVec, hitX, hitY, hitZ));
    }

    public static boolean hasLineOfSightToFace(
            WorldServer world,
            Vec3d eyes,
            Vec3d hitVec,
            BlockPos expectedPos,
            EnumFacing expectedFace,
            boolean bridgeMode) {
        Vec3d delta = hitVec.subtract(eyes);
        if (delta.lengthSquared() < 1e-6D) {
            return true;
        }
        Vec3d rayEnd = hitVec.add(delta.normalize().scale(0.18D));
        RayTraceResult hit = world.rayTraceBlocks(eyes, rayEnd, false, true, false);
        if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK) {
            return false;
        }
        if (!expectedPos.equals(hit.getBlockPos())) {
            BlockPos targetPos = expectedPos.offset(expectedFace);
            if (targetPos.equals(hit.getBlockPos()) && world.isBlockLoaded(targetPos)) {
                IBlockState hitState = world.getBlockState(targetPos);
                if (!hitState.getMaterial().isLiquid() && hitState.getBlock().isReplaceable(world, targetPos)) {
                    double dot = (eyes.x - hitVec.x) * expectedFace.getXOffset()
                            + (eyes.y - hitVec.y) * expectedFace.getYOffset()
                            + (eyes.z - hitVec.z) * expectedFace.getZOffset();
                    return dot >= -0.05D;
                }
            }
            return false;
        }
        return hit.sideHit == expectedFace || (bridgeMode && hit.sideHit == EnumFacing.UP);
    }

    public static boolean isAimedAt(EntityAutomaton bot, Vec3d eyes, Vec3d target) {
        double dx = target.x - eyes.x;
        double dy = target.y - eyes.y;
        double dz = target.z - eyes.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float desiredPitch = MathHelper.clamp((float) (-(MathHelper.atan2(dy, horiz) * (180.0D / Math.PI))), -90.0F, 90.0F);
        float pitchErr = Math.abs(desiredPitch - bot.rotationPitch);
        double maxErr = AutomataConfig.constructionAimToleranceDeg;
        if (horiz < 0.45D) {
            return pitchErr <= maxErr;
        }
        float desiredYaw = (float) (MathHelper.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float yawErr = Math.abs(MathHelper.wrapDegrees(desiredYaw - bot.rotationYaw));
        return yawErr <= maxErr && pitchErr <= maxErr;
    }

    public static float computeDesiredYaw(Vec3d eyes, Vec3d target, float fallbackYaw) {
        double dx = target.x - eyes.x;
        double dz = target.z - eyes.z;
        if (dx * dx + dz * dz < 1e-4D) {
            return fallbackYaw;
        }
        return (float) (MathHelper.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
    }

    public static float computeDesiredPitch(Vec3d eyes, Vec3d target) {
        double dx = target.x - eyes.x;
        double dy = target.y - eyes.y;
        double dz = target.z - eyes.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        return MathHelper.clamp((float) (-(MathHelper.atan2(dy, horiz) * (180.0D / Math.PI))), -89.5F, 89.5F);
    }
}
