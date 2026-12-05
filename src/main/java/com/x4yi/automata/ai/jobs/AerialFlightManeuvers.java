package com.x4yi.automata.ai.jobs;

import java.util.List;

import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.movement.CellClassifier;
import com.x4yi.automata.movement.FlightController;

final class AerialFlightManeuvers {

    static final double MAX_LEAD_TICKS = 10.0D;
    static final double LEAD_SPEED_DIVISOR = 0.70D;
    static final double MAX_LEAD_OFFSET = 6.0D;
    static final double DIVE_CUT_DY_THRESHOLD = 1.4D;
    static final double CLIMB_THRUST_DY_THRESHOLD = 1.2D;
    static final double DIVE_HORIZONTAL_THRUST = 0.065D;
    static final float MIN_AERIAL_THROTTLE = 0.35F;
    static final float HOVER_CLIMB_THROTTLE = 0.72F;
    static final float HOVER_LEVEL_THROTTLE = 0.38F;
    static final double FULL_THROTTLE_DIST = 4.0D;
    static final double ALLY_SEPARATION_SCAN_RADIUS = 12.0D;
    static final double ALLY_SEPARATION_MIN_GAP = 2.6D;
    static final double ALLY_SEPARATION_VERTICAL_WEIGHT = 0.75D;
    static final double CEILING_HEADROOM_MARGIN = 2.2D;
    static final double SURFACE_CLEARANCE_Y = 2.0D;
    static final double MIN_WORLD_Y = 2.0D;
    static final double MAX_WORLD_Y = 250.0D;
    static final double HOVER_GLIDE_OVER_DY = 1.25D;
    static final double HOVER_CLIMB_DY = 0.45D;
    static final float MAX_AIM_PITCH_DEG = 80.0F;
    private static final int FLOOR_PROBE_DEPTH = 3;
    private static final int CEILING_PROBE_HEIGHT = 4;
    private static final int CLIMB_HEADROOM_MIN_DY = 2;
    private static final int CLIMB_HEADROOM_MAX_DY = 3;
    private static final int MAX_WORLD_BLOCK_Y = 254;
    private static final int EMERGENCY_LAND_RADIUS = 10;
    private static final int EMERGENCY_LAND_DEPTH = 32;
    private static final long EMERGENCY_LAND_CACHE_TICKS = 10L;
    private static final double HOVER_GLIDE_EXIT_DY = 0.55D;
    private static final double MIN_DIST_SQ_EPSILON = 1.0E-4D;

    private AerialFlightManeuvers() {}

    static void predictTargetPos(
            EntityAutomaton bot,
            EntityLivingBase target,
            double leadScale,
            double[] outXyz) {
        double dist = Math.sqrt(Math.max(0.0D, bot.getDistanceSq(target)));
        double leadTicks = MathHelper.clamp((dist / LEAD_SPEED_DIVISOR) * leadScale, 0.0D, MAX_LEAD_TICKS);
        double vx = target.motionX;
        double vy = target.onGround ? 0.0D : target.motionY;
        double vz = target.motionZ;
        outXyz[0] = target.posX + MathHelper.clamp(vx * leadTicks, -MAX_LEAD_OFFSET, MAX_LEAD_OFFSET);
        outXyz[1] = target.posY + MathHelper.clamp(vy * leadTicks, -MAX_LEAD_OFFSET, MAX_LEAD_OFFSET);
        outXyz[2] = target.posZ + MathHelper.clamp(vz * leadTicks, -MAX_LEAD_OFFSET, MAX_LEAD_OFFSET);
    }

    static void computeAllySeparation3D(
            AutomatonAIContext ctx,
            EntityAutomaton bot,
            double minGap,
            double[] outXyz) {
        outXyz[0] = 0.0D;
        outXyz[1] = 0.0D;
        outXyz[2] = 0.0D;
        if (minGap <= 0.0D) {
            return;
        }
        List<EntityLivingBase> friendlies = ctx.getNearbyFriendlies(ALLY_SEPARATION_SCAN_RADIUS);
        if (friendlies.isEmpty()) {
            return;
        }
        double minGapSq = minGap * minGap;
        int selfId = bot.getEntityId();
        for (int i = 0, n = friendlies.size(); i < n; i++) {
            EntityLivingBase other = friendlies.get(i);
            if (!(other instanceof EntityAutomaton ally)
                    || ally == bot
                    || !ally.isEntityAlive()
                    || ally.isDowned()
                    || (ally.onGround && !ally.isFlightActive())) {
                continue;
            }
            double dx = bot.posX - ally.posX;
            double dy = bot.posY - ally.posY;
            double dz = bot.posZ - ally.posZ;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq >= minGapSq) {
                continue;
            }
            if (distSq < MIN_DIST_SQ_EPSILON) {
                double angle = ((selfId ^ ally.getEntityId()) & 7) * (Math.PI * 0.25D);
                outXyz[0] += Math.cos(angle);
                outXyz[1] += (selfId > ally.getEntityId()) ? 0.6D : -0.4D;
                outXyz[2] += Math.sin(angle);
                continue;
            }
            double dist = Math.sqrt(distSq);
            double weight = (minGap - dist) / minGap;
            outXyz[0] += (dx / dist) * weight;
            outXyz[1] += (dy / dist) * weight * ALLY_SEPARATION_VERTICAL_WEIGHT;
            outXyz[2] += (dz / dist) * weight;
        }
    }

    static double clampSafeAerialY(
            WorldServer world,
            double x,
            double desiredY,
            double z,
            BlockPos.MutableBlockPos cursor) {
        return clampSafeAerialY(world, x, desiredY, z, SURFACE_CLEARANCE_Y, cursor);
    }

    static double clampSafeAerialY(
            WorldServer world,
            double x,
            double desiredY,
            double z,
            double floorClearance,
            BlockPos.MutableBlockPos cursor) {
        double clamped = MathHelper.clamp(desiredY, MIN_WORLD_Y, MAX_WORLD_Y);
        int bx = MathHelper.floor(x);
        int bz = MathHelper.floor(z);

        int baseY = Math.max(1, MathHelper.floor(clamped));
        double floorMinY = MIN_WORLD_Y;
        boolean hazardousFloor = false;
        for (int dy = 0; dy >= -FLOOR_PROBE_DEPTH; dy--) {
            int y = baseY + dy;
            if (y < 1) {
                break;
            }
            cursor.setPos(bx, y, bz);
            if (!world.isBlockLoaded(cursor)) {
                break;
            }
            Material mat = world.getBlockState(cursor).getMaterial();
            if (mat.blocksMovement() || mat == Material.WATER || mat == Material.LAVA || mat == Material.FIRE) {
                hazardousFloor = mat == Material.LAVA || mat == Material.FIRE || mat == Material.WATER;
                double clearance = hazardousFloor ? SURFACE_CLEARANCE_Y : floorClearance;
                floorMinY = Math.max(floorMinY, y + clearance);
                clamped = Math.max(clamped, floorMinY);
                break;
            }
        }

        int clearedY = Math.max(1, MathHelper.floor(clamped));
        for (int dy = 1; dy <= CEILING_PROBE_HEIGHT; dy++) {
            int y = clearedY + dy;
            if (y > MAX_WORLD_BLOCK_Y) {
                break;
            }
            cursor.setPos(bx, y, bz);
            if (!world.isBlockLoaded(cursor)) {
                break;
            }
            if (!CellClassifier.isPassable(world, cursor)) {
                double maxAllowed = y - CEILING_HEADROOM_MARGIN;
                double minFloorBound = hazardousFloor ? floorMinY : MIN_WORLD_Y;
                clamped = Math.min(clamped, Math.max(minFloorBound, maxAllowed));
                break;
            }
        }
        return MathHelper.clamp(clamped, MIN_WORLD_Y, MAX_WORLD_Y);
    }

    static double resolveSafeAerialY(double desiredY, @javax.annotation.Nullable Integer floorBlockY, @javax.annotation.Nullable Integer ceilingBlockY) {
        double clamped = MathHelper.clamp(desiredY, MIN_WORLD_Y, MAX_WORLD_Y);
        if (floorBlockY != null) {
            clamped = Math.max(clamped, floorBlockY + SURFACE_CLEARANCE_Y);
        }
        if (ceilingBlockY != null) {
            clamped = Math.min(clamped, Math.max(MIN_WORLD_Y, ceilingBlockY - CEILING_HEADROOM_MARGIN));
        }
        return MathHelper.clamp(clamped, MIN_WORLD_Y, MAX_WORLD_Y);
    }

    static boolean hasClearClimbHeadroom(WorldServer world, EntityAutomaton bot, BlockPos.MutableBlockPos cursor) {
        int bx = MathHelper.floor(bot.posX);
        int by = MathHelper.floor(bot.posY);
        int bz = MathHelper.floor(bot.posZ);
        for (int dy = CLIMB_HEADROOM_MIN_DY; dy <= CLIMB_HEADROOM_MAX_DY; dy++) {
            cursor.setPos(bx, by + dy, bz);
            if (!world.isBlockLoaded(cursor) || !CellClassifier.isPassable(world, cursor)) {
                return false;
            }
        }
        return true;
    }

    static void flyTowardAnchor3D(
            WorldServer world,
            EntityAutomaton bot,
            long worldTime,
            double goalX,
            double goalY,
            double goalZ,
            boolean allowDiveCut,
            float turnRateDeg,
            BlockPos.MutableBlockPos cursor) {
        double dx = goalX - bot.posX;
        double dy = goalY - bot.posY;
        double dz = goalZ - bot.posZ;
        double dist3d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double steerTargetY = goalY + bot.getEyeHeight() * 0.5D;

        boolean diveCut = allowDiveCut && dy < -DIVE_CUT_DY_THRESHOLD;
        if (diveCut) {
            bot.getFlightController().armGlideDescent();
            FlightController.steerToward(bot, goalX, steerTargetY, goalZ, turnRateDeg, 1.0F);
            FlightController.applyHorizontalGlideThrust(bot, goalX, goalZ, DIVE_HORIZONTAL_THRUST);
            return;
        }

        float throttle = dy > CLIMB_THRUST_DY_THRESHOLD
                ? 1.0F
                : (float) MathHelper.clamp(dist3d / FULL_THROTTLE_DIST, MIN_AERIAL_THROTTLE, 1.0D);
        bot.getFlightController().commandFlight(worldTime, true, throttle);
        FlightController.steerToward(bot, goalX, steerTargetY, goalZ, turnRateDeg, throttle);
        if (dy > CLIMB_THRUST_DY_THRESHOLD && hasClearClimbHeadroom(world, bot, cursor)) {
            FlightController.applyVerticalClimbAssist(bot, dy);
        }
    }

    static void stabilizeAndAimForShot(
            WorldServer world,
            EntityAutomaton bot,
            CombatJobSupport.CombatTacticsState state,
            long worldTime,
            double holdX,
            double holdY,
            double holdZ,
            double orbitAzimuthRad,
            int orbitSign,
            float aimYaw,
            float aimPitch,
            BlockPos.MutableBlockPos cursor) {
        double dx = holdX - bot.posX;
        double dy = holdY - bot.posY;
        double dz = holdZ - bot.posZ;
        double horiz = Math.sqrt(dx * dx + dz * dz);

        if (state.aerialHoverGliding) {
            if (dy > -HOVER_GLIDE_EXIT_DY) {
                state.aerialHoverGliding = false;
            }
        } else if (dy < -HOVER_GLIDE_OVER_DY) {
            state.aerialHoverGliding = true;
        }

        if (state.aerialHoverGliding) {
            bot.getFlightController().armGlideDescent();
            if (horiz > 1.5D) {
                FlightController.applyHorizontalGlideThrust(bot, holdX, holdZ, DIVE_HORIZONTAL_THRUST * 0.5D);
            }
        } else {
            float throttle = dy > HOVER_CLIMB_DY ? HOVER_CLIMB_THROTTLE : HOVER_LEVEL_THROTTLE;
            float thrustYaw = computeHoverThrustYaw(dx, dz, horiz, orbitAzimuthRad, orbitSign);
            float thrustPitch = FlightController.computeTargetPitchDeg(bot, dy, Math.max(1.0D, horiz), throttle);
            bot.getFlightController().commandHoverFlight(worldTime, thrustYaw, thrustPitch, throttle);
            if (dy > CLIMB_THRUST_DY_THRESHOLD && hasClearClimbHeadroom(world, bot, cursor)) {
                FlightController.applyVerticalClimbAssist(bot, dy);
            }
        }
        bot.rotationYaw = aimYaw;
        bot.rotationYawHead = aimYaw;
        bot.rotationPitch = MathHelper.clamp(aimPitch, -MAX_AIM_PITCH_DEG, MAX_AIM_PITCH_DEG);
    }

    static float computeHoverThrustYaw(
            double dx,
            double dz,
            double horiz,
            double orbitAzimuthRad,
            int orbitSign) {
        if (horiz > 0.25D) {
            return FlightController.computeYawDeg(dx, dz);
        }
        double tangentRad = orbitAzimuthRad + (orbitSign >= 0 ? Math.PI * 0.5D : -Math.PI * 0.5D);
        return FlightController.computeYawDeg(Math.cos(tangentRad), Math.sin(tangentRad));
    }

    static boolean findSafeEmergencyLandingPointCached(
            WorldServer world,
            EntityAutomaton bot,
            CombatJobSupport.CombatTacticsState state,
            long now,
            double[] outXyz) {
        if (state.cachedEmergencyLandTick != Long.MIN_VALUE
                && now >= state.cachedEmergencyLandTick
                && (now - state.cachedEmergencyLandTick) < EMERGENCY_LAND_CACHE_TICKS) {
            if (state.cachedEmergencyLandFound) {
                outXyz[0] = state.cachedEmergencyLandXyz[0];
                outXyz[1] = state.cachedEmergencyLandXyz[1];
                outXyz[2] = state.cachedEmergencyLandXyz[2];
                return true;
            }
            return false;
        }
        boolean found = findSafeEmergencyLandingPoint(world, bot, state.aerialPosScratch, state.cachedEmergencyLandXyz);
        state.cachedEmergencyLandTick = now;
        state.cachedEmergencyLandFound = found;
        if (found) {
            outXyz[0] = state.cachedEmergencyLandXyz[0];
            outXyz[1] = state.cachedEmergencyLandXyz[1];
            outXyz[2] = state.cachedEmergencyLandXyz[2];
        }
        return found;
    }

    static boolean findTacticalLandingPointNearTargetCached(
            WorldServer world,
            EntityAutomaton bot,
            double targetX,
            double targetY,
            double targetZ,
            CombatJobSupport.CombatTacticsState state,
            long now,
            double[] outXyz) {
        if (state.cachedTacticalLandTick != Long.MIN_VALUE
                && now >= state.cachedTacticalLandTick
                && (now - state.cachedTacticalLandTick) < EMERGENCY_LAND_CACHE_TICKS) {
            if (state.cachedTacticalLandFound) {
                outXyz[0] = state.cachedTacticalLandXyz[0];
                outXyz[1] = state.cachedTacticalLandXyz[1];
                outXyz[2] = state.cachedTacticalLandXyz[2];
                return true;
            }
            return false;
        }
        boolean found = findTacticalLandingPointNearTarget(
                world, bot, targetX, targetY, targetZ, state.aerialPosScratch, state.cachedTacticalLandXyz);
        state.cachedTacticalLandTick = now;
        state.cachedTacticalLandFound = found;
        if (found) {
            outXyz[0] = state.cachedTacticalLandXyz[0];
            outXyz[1] = state.cachedTacticalLandXyz[1];
            outXyz[2] = state.cachedTacticalLandXyz[2];
        }
        return found;
    }

    static boolean findTacticalLandingPointNearTarget(
            WorldServer world,
            EntityAutomaton bot,
            double targetX,
            double targetY,
            double targetZ,
            BlockPos.MutableBlockPos cursor,
            double[] outXyz) {
        int originX = MathHelper.floor(bot.posX);
        int originY = Math.min(MAX_WORLD_BLOCK_Y, MathHelper.floor(bot.posY));
        int originZ = MathHelper.floor(bot.posZ);
        int startY = Math.max(1, originY - 1);
        double bestScore = Double.MAX_VALUE;
        boolean found = false;
        for (int dx = -EMERGENCY_LAND_RADIUS; dx <= EMERGENCY_LAND_RADIUS; dx += 2) {
            for (int dz = -EMERGENCY_LAND_RADIUS; dz <= EMERGENCY_LAND_RADIUS; dz += 2) {
                int x = originX + dx;
                int z = originZ + dz;
                int minY = Math.max(1, originY - EMERGENCY_LAND_DEPTH);
                for (int y = startY; y >= minY; y--) {
                    cursor.setPos(x, y, z);
                    if (!world.isBlockLoaded(cursor)) {
                        break;
                    }
                    Material mat = world.getBlockState(cursor).getMaterial();
                    if (mat == Material.LAVA || mat == Material.FIRE || mat == Material.WATER) {
                        break;
                    }
                    if (CellClassifier.isSolidSupport(world, cursor)) {
                        cursor.setPos(x, y + 1, z);
                        boolean aboveClear = CellClassifier.isAir(world, cursor);
                        cursor.setPos(x, y + 2, z);
                        if (aboveClear && CellClassifier.isAir(world, cursor)) {
                            double lx = x + 0.5D;
                            double ly = y + 1.0D;
                            double lz = z + 0.5D;
                            double tdx = lx - targetX;
                            double tdy = ly - targetY;
                            double tdz = lz - targetZ;
                            double score = (tdx * tdx + tdz * tdz) + (tdy * tdy * 1.5D) + ((dx * dx + dz * dz) * 0.25D);
                            if (score < bestScore) {
                                bestScore = score;
                                outXyz[0] = lx;
                                outXyz[1] = ly;
                                outXyz[2] = lz;
                                found = true;
                            }
                        }
                        break;
                    }
                }
            }
        }
        return found;
    }

    static boolean findSafeEmergencyLandingPoint(
            WorldServer world,
            EntityAutomaton bot,
            BlockPos.MutableBlockPos cursor,
            double[] outXyz) {
        int originX = MathHelper.floor(bot.posX);
        int originY = Math.min(MAX_WORLD_BLOCK_Y, MathHelper.floor(bot.posY));
        int originZ = MathHelper.floor(bot.posZ);
        int startY = Math.max(1, originY - 1);
        double bestDistSq = Double.MAX_VALUE;
        boolean found = false;
        for (int dx = -EMERGENCY_LAND_RADIUS; dx <= EMERGENCY_LAND_RADIUS; dx += 2) {
            for (int dz = -EMERGENCY_LAND_RADIUS; dz <= EMERGENCY_LAND_RADIUS; dz += 2) {
                int x = originX + dx;
                int z = originZ + dz;
                int minY = Math.max(1, originY - EMERGENCY_LAND_DEPTH);
                for (int y = startY; y >= minY; y--) {
                    cursor.setPos(x, y, z);
                    if (!world.isBlockLoaded(cursor)) {
                        break;
                    }
                    Material mat = world.getBlockState(cursor).getMaterial();
                    if (mat == Material.LAVA || mat == Material.FIRE || mat == Material.WATER) {
                        break;
                    }
                    if (CellClassifier.isSolidSupport(world, cursor)) {
                        cursor.setPos(x, y + 1, z);
                        boolean aboveClear = CellClassifier.isAir(world, cursor);
                        cursor.setPos(x, y + 2, z);
                        if (aboveClear && CellClassifier.isAir(world, cursor)) {
                            double dSq = dx * dx + dz * dz;
                            if (dSq < bestDistSq) {
                                bestDistSq = dSq;
                                outXyz[0] = x + 0.5D;
                                outXyz[1] = y + 1.0D;
                                outXyz[2] = z + 0.5D;
                                found = true;
                            }
                        }
                        break;
                    }
                }
            }
        }
        return found;
    }
}
