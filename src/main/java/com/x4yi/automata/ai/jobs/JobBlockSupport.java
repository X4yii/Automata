
package com.x4yi.automata.ai.jobs;

import java.util.function.Predicate;

import javax.annotation.Nullable;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.oredict.OreDictionary;

import com.x4yi.automata.ai.AutomatonAIContext;
import com.x4yi.automata.ai.AutomatonTaskConfig;
import com.x4yi.automata.ai.EquipmentSelector;
import com.x4yi.automata.entity.EntityAutomaton;
import com.x4yi.automata.world.FakePlayerService;
import com.x4yi.automata.world.MiningProgressController;

public final class JobBlockSupport {

    static final double INTERACT_REACH_SQ = 20.25D;
    private static final int DEFAULT_SCAN_RADIUS = 12;

    private JobBlockSupport() {}

    static boolean isWithinReachDistance(EntityAutomaton bot, BlockPos target) {
        return bot.getDistanceSqToCenter(target) <= INTERACT_REACH_SQ;
    }

    public static boolean isWithinReach(EntityAutomaton bot, BlockPos target) {
        if (!isWithinReachDistance(bot, target)) {
            return false;
        }
        if (bot.world instanceof WorldServer worldServer) {
            return findBlockingBlockOnSight(bot, worldServer, target) == null;
        }
        return true;
    }

    @Nullable
    public static BlockPos findBlockingBlockOnSight(EntityAutomaton bot, WorldServer world, BlockPos target) {
        Vec3d eyes = new Vec3d(bot.posX, bot.posY + bot.getEyeHeight(), bot.posZ);
        Vec3d center = new Vec3d(target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D);
        RayTraceResult centerHit = world.rayTraceBlocks(eyes, center, false, true, false);
        if (centerHit == null || centerHit.typeOfHit != RayTraceResult.Type.BLOCK || target.equals(centerHit.getBlockPos())) {
            return null;
        }
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos neighbor = target.offset(face);
            if (!world.isBlockLoaded(neighbor) || !isPassableCell(world, neighbor)) {
                continue;
            }
            Vec3d facePoint = new Vec3d(
                    target.getX() + 0.5D + face.getXOffset() * 0.45D,
                    target.getY() + 0.5D + face.getYOffset() * 0.45D,
                    target.getZ() + 0.5D + face.getZOffset() * 0.45D);
            RayTraceResult faceHit = world.rayTraceBlocks(eyes, facePoint, false, true, false);
            if (faceHit == null || faceHit.typeOfHit != RayTraceResult.Type.BLOCK || target.equals(faceHit.getBlockPos())) {
                return null;
            }
        }
        return centerHit.getBlockPos();
    }

    static boolean isLeafBlock(WorldServer world, BlockPos pos) {
        if (!world.isBlockLoaded(pos) || world.isAirBlock(pos)) {
            return false;
        }
        IBlockState state = world.getBlockState(pos);
        return state.getMaterial() == Material.LEAVES || state.getBlock().isLeaves(state, world, pos);
    }

    static int[] computeWorkerSectorForSquad(AutomatonAIContext ctx, net.minecraft.util.ResourceLocation jobId) {
        EntityAutomaton bot = ctx.getAutomaton();
        if (!ctx.getTaskConfig().isSquadCooperation()) {
            return new int[] {0, 1};
        }
        java.util.List<Integer> peerIds = new java.util.ArrayList<>();
        for (net.minecraft.entity.EntityLivingBase entity : ctx.getNearbyLivingEntities(32.0D)) {
            if (entity instanceof EntityAutomaton ally
                    && ally != bot
                    && ally.isEntityAlive()
                    && !ally.isDowned()
                    && bot.isAlliedWith(ally)
                    && jobId.equals(ally.getTaskConfig().getJobId())) {
                peerIds.add(ally.getEntityId());
            }
        }
        return com.x4yi.automata.coordination.SquadBlackboard.computeSquadWorkerIndex(bot.getEntityId(), peerIds);
    }

    static boolean tryReserve(AutomatonAIContext ctx, BlockPos pos) {
        return JobReservationHelper.tryReserveApproaching(ctx, pos);
    }

    static void release(AutomatonAIContext ctx, BlockPos pos) {
        JobReservationHelper.release(ctx, pos);
    }

    static boolean breakBlockWithBestTool(AutomatonAIContext ctx, BlockPos pos) {
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        IBlockState state = world.getBlockState(pos);
        updateNeededToolForBlock(bot, world, pos);
        if (!canHarvestBlockWithAvailableTool(bot, world, pos, state)) {
            return false;
        }
        bot.motionX *= 0.4D;
        bot.motionZ *= 0.4D;
        bot.setMoveForward(0.0F);
        bot.setMoveStrafing(0.0F);
        bot.setSprinting(false);
        ctx.getMovement().lookAtBlockFace(pos);
        if (!ctx.getMovement().isAlignedWithBlock(pos, 45.0F)) {
            return false;
        }
        if (MiningProgressController.shouldDeferMiningInAir(bot.onGround, bot.isInWater(), bot.isOnLadder())) {
            return false;
        }
        JobReservationHelper.tryReserveBreaking(ctx, pos);
        boolean broken = ctx.getMiningController().stepBreakBlock(world, bot, pos);
        if (broken) {
            release(ctx, pos);
        }
        return broken;
    }

    public static boolean canHarvestBlockWithAvailableTool(
            EntityAutomaton bot,
            WorldServer world,
            BlockPos pos,
            IBlockState state) {
        if (state.getMaterial().isToolNotRequired()) {
            return true;
        }
        String toolClass = state.getBlock().getHarvestTool(state);
        int requiredLevel = state.getBlock().getHarvestLevel(state);
        if (toolClass == null || requiredLevel < 0) {
            return true;
        }
        return hasHarvestToolWithLevel(bot, toolClass, requiredLevel, state);
    }

    private static void updateNeededToolForBlock(EntityAutomaton bot, WorldServer world, BlockPos pos) {
        IBlockState state = world.getBlockState(pos);
        String toolClass = state.getBlock().getHarvestTool(state);
        if (toolClass == null) {
            bot.clearNeededTool();
            return;
        }
        int requiredLevel = Math.max(0, state.getBlock().getHarvestLevel(state));
        byte code = switch (toolClass) {
            case "pickaxe" -> EntityAutomaton.NEEDED_TOOL_PICKAXE;
            case "axe" -> EntityAutomaton.NEEDED_TOOL_AXE;
            case "shovel" -> EntityAutomaton.NEEDED_TOOL_SHOVEL;
            default -> EntityAutomaton.NEEDED_TOOL_NONE;
        };
        if (code == EntityAutomaton.NEEDED_TOOL_NONE) {
            bot.clearNeededTool();
            return;
        }
        if (hasHarvestToolWithLevel(bot, toolClass, requiredLevel, state)) {
            bot.clearNeededTool();
        } else {
            bot.setNeededTool(code);
        }
    }

    private static boolean hasHarvestToolWithLevel(
            EntityAutomaton bot,
            String toolClass,
            int requiredLevel,
            IBlockState state) {
        if (matchesHarvestTool(bot.getHeldItemMainhand(), toolClass, requiredLevel, state)) {
            return true;
        }
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            if (matchesHarvestTool(inv.getStackInSlot(i), toolClass, requiredLevel, state)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesHarvestTool(
            ItemStack stack,
            String toolClass,
            int requiredLevel,
            IBlockState state) {
        if (stack.isEmpty() || !com.x4yi.automata.ai.EquipmentSelector.hasSafeDurability(stack)) {
            return false;
        }
        int level = stack.getItem().getHarvestLevel(stack, toolClass, null, state);
        if (level >= requiredLevel) {
            return true;
        }
        return stack.canHarvestBlock(state);
    }

    static boolean useMatchingInventoryItemOnFace(
            AutomatonAIContext ctx,
            BlockPos targetPos,
            EnumFacing face,
            Predicate<ItemStack> matcher) {
        EntityAutomaton bot = ctx.getAutomaton();
        IItemHandlerModifiable inv = bot.getInventory().getCombinedInventory();
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack candidate = inv.getStackInSlot(i);
            if (!candidate.isEmpty() && matcher.test(candidate)) {
                ItemStack prevMain = bot.getHeldItemMainhand().copy();
                ItemStack extracted = inv.extractItem(i, candidate.getCount(), false);
                bot.setHeldItem(EnumHand.MAIN_HAND, extracted);
                ctx.getMovement().lookAtBlockFace(targetPos, face);
                EnumActionResult res = FakePlayerService.tryUseItemOnBlock(
                        ctx.getWorld(), bot, EnumHand.MAIN_HAND, targetPos, face, 0.5F, 0.5F, 0.5F);
                if (res == EnumActionResult.SUCCESS) {
                    bot.swingArm(EnumHand.MAIN_HAND);
                }
                ItemStack remaining = bot.getHeldItemMainhand().copy();
                bot.setHeldItem(EnumHand.MAIN_HAND, prevMain);
                if (!remaining.isEmpty()) {
                    ItemStack leftover = inv.insertItem(i, remaining, false);
                    if (!leftover.isEmpty()) {
                        bot.entityDropItem(leftover, 0.0F);
                    }
                }
                return res == EnumActionResult.SUCCESS;
            }
        }
        return false;
    }

    public static boolean matchesOreDict(ItemStack stack, String oreName) {
        if (stack.isEmpty()) {
            return false;
        }
        int targetId = OreDictionary.getOreID(oreName);
        for (int id : OreDictionary.getOreIDs(stack)) {
            if (id == targetId) {
                return true;
            }
        }
        return false;
    }

    static AreaBounds resolveBounds(AutomatonTaskConfig config, BlockPos fallbackCenter, int verticalRadius) {
        BlockPos p1 = config.getPos1();
        BlockPos p2 = config.getPos2();
        if (p1 != null && p2 != null) {
            return new AreaBounds(
                    Math.min(p1.getX(), p2.getX()),
                    Math.max(0, Math.min(p1.getY(), p2.getY())),
                    Math.min(p1.getZ(), p2.getZ()),
                    Math.max(p1.getX(), p2.getX()),
                    Math.min(255, Math.max(p1.getY(), p2.getY())),
                    Math.max(p1.getZ(), p2.getZ()));
        }
        BlockPos center = p1 != null ? p1 : fallbackCenter;
        return new AreaBounds(
                center.getX() - DEFAULT_SCAN_RADIUS,
                Math.max(0, center.getY() - verticalRadius),
                center.getZ() - DEFAULT_SCAN_RADIUS,
                center.getX() + DEFAULT_SCAN_RADIUS,
                Math.min(255, center.getY() + verticalRadius),
                center.getZ() + DEFAULT_SCAN_RADIUS);
    }

    @Nullable
    static BlockPos findNearestStandingSpot(WorldServer world, BlockPos target) {
        BlockPos fallbackWaterSpot = null;
        for (int dy : new int[] {0, -1, 1}) {
            for (EnumFacing facing : EnumFacing.HORIZONTALS) {
                BlockPos side = target.offset(facing).add(0, dy, 0);
                if (isWalkableDrySpot(world, side)) {
                    return side;
                }
                if (fallbackWaterSpot == null && isWalkableSpot(world, side) && !isLiquidOrFire(world, side)) {
                    fallbackWaterSpot = side;
                }
            }
        }
        BlockPos above = target.up();
        if (world.isBlockLoaded(target)
                && world.getBlockState(target).getMaterial().isSolid()
                && isPassableCell(world, above)
                && isPassableCell(world, above.up())
                && !isLiquidOrFire(world, above)) {
            return above;
        }
        return fallbackWaterSpot;
    }

    @Nullable
    static BlockPos findScaffoldApproachSpot(WorldServer world, EntityAutomaton bot, BlockPos target) {
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (int dy = -2; dy <= 1; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    BlockPos candidate = target.add(dx, dy, dz);
                    if (candidate.distanceSq(target) > 12.0D || !world.isBlockLoaded(candidate)) {
                        continue;
                    }
                    if (!isPassableCell(world, candidate) || !isPassableCell(world, candidate.up())) {
                        continue;
                    }
                    if (isLiquidOrFire(world, candidate) || isLiquidOrFire(world, candidate.up())) {
                        continue;
                    }
                    if (!hasScaffoldBaseBelow(world, candidate, 6)) {
                        continue;
                    }
                    double score = bot.getDistanceSqToCenter(candidate) + Math.max(0, candidate.getY() - (int) bot.posY) * 2.0D;
                    if (score < bestScore) {
                        bestScore = score;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    private static boolean hasScaffoldBaseBelow(WorldServer world, BlockPos feet, int maxDrop) {
        for (int i = 1; i <= maxDrop; i++) {
            BlockPos below = feet.down(i);
            if (!world.isBlockLoaded(below)) {
                return false;
            }
            if (world.getBlockState(below).getMaterial().isSolid()) {
                return true;
            }
            if (world.getBlockState(below).getMaterial() == Material.LAVA) {
                return false;
            }
        }
        return false;
    }

    private static boolean isWalkableDrySpot(WorldServer world, BlockPos feet) {
        return isWalkableSpot(world, feet)
                && world.getBlockState(feet).getMaterial() != Material.WATER
                && world.getBlockState(feet.up()).getMaterial() != Material.WATER
                && !isLiquidOrFire(world, feet)
                && !isLiquidOrFire(world, feet.up());
    }

    private static boolean isLiquidOrFire(WorldServer world, BlockPos pos) {
        Material mat = world.getBlockState(pos).getMaterial();
        return mat == Material.LAVA || mat == Material.FIRE;
    }

    private static boolean isWalkableSpot(WorldServer world, BlockPos feet) {
        if (!world.isBlockLoaded(feet)) {
            return false;
        }
        return world.getBlockState(feet.down()).getMaterial().isSolid()
                && isPassableCell(world, feet)
                && isPassableCell(world, feet.up());
    }

    private static boolean isPassableCell(WorldServer world, BlockPos pos) {
        return world.isAirBlock(pos) || world.getBlockState(pos).getCollisionBoundingBox(world, pos) == null;
    }

    public static final int AUTO_LIGHT_THRESHOLD = 7;
    private static final int MIN_TORCH_LIGHT_VALUE = 10;
    private static final double BASE_DEPENDENT_MAX_Y = 0.25D;

    public static boolean isBlockBlacklisted(net.minecraft.block.state.IBlockState state) {
        return com.x4yi.automata.config.AutomataConfig.isBlockBlacklisted(state.getBlock());
    }

    public static boolean isTorchBlock(WorldServer world, BlockPos pos, net.minecraft.block.state.IBlockState state) {
        net.minecraft.block.Block block = state.getBlock();
        if (block instanceof net.minecraft.block.BlockTorch) {
            return true;
        }
        Material mat = state.getMaterial();
        if (mat.isLiquid()
                || mat == Material.FIRE
                || mat == Material.PORTAL
                || com.x4yi.automata.movement.HazardBlockClassifier.isCustomFireBlock(world, pos, state)) {
            return false;
        }
        return !state.isFullCube()
                && !state.isOpaqueCube()
                && !block.hasTileEntity(state)
                && state.getCollisionBoundingBox(world, pos) == null
                && state.getLightValue(world, pos) >= MIN_TORCH_LIGHT_VALUE;
    }

    public static boolean isTorchItem(net.minecraft.item.ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof net.minecraft.item.ItemBlock itemBlock)) {
            return false;
        }
        net.minecraft.block.Block block = itemBlock.getBlock();
        if (block instanceof net.minecraft.block.BlockTorch) {
            return true;
        }
        int[] oreIds = net.minecraftforge.oredict.OreDictionary.getOreIDs(stack);
        for (int oreId : oreIds) {
            if ("torch".equalsIgnoreCase(net.minecraftforge.oredict.OreDictionary.getOreName(oreId))) {
                return true;
            }
        }
        net.minecraft.block.state.IBlockState def = block.getDefaultState();
        return !def.isFullCube()
                && !def.isOpaqueCube()
                && !block.hasTileEntity(def)
                && def.getLightValue() >= MIN_TORCH_LIGHT_VALUE;
    }

    public static boolean isBaseDependentBlock(WorldServer world, BlockPos pos, net.minecraft.block.state.IBlockState state) {
        net.minecraft.block.Block block = state.getBlock();
        Material mat = state.getMaterial();
        if (mat == Material.AIR
                || mat.isLiquid()
                || mat == Material.WEB
                || block instanceof net.minecraft.block.BlockVine
                || state.isFullCube()
                || state.isOpaqueCube()
                || block.hasTileEntity(state)
                || isTorchBlock(world, pos, state)) {
            return false;
        }
        if (block instanceof net.minecraft.block.BlockDoor
                || block instanceof net.minecraft.block.BlockTrapDoor
                || block instanceof net.minecraft.block.BlockFence
                || block instanceof net.minecraft.block.BlockFenceGate
                || block instanceof net.minecraft.block.BlockWall
                || block instanceof net.minecraft.block.BlockSlab
                || block instanceof net.minecraft.block.BlockStairs
                || block instanceof net.minecraft.block.BlockLadder
                || block instanceof net.minecraft.block.BlockTripWire
                || block instanceof net.minecraft.block.BlockButton
                || block instanceof net.minecraft.block.BlockLever) {
            return false;
        }
        if (block instanceof net.minecraftforge.common.IPlantable
                || mat == Material.PLANTS
                || mat == Material.SNOW
                || mat == Material.CARPET
                || mat == Material.CIRCUITS) {
            return true;
        }
        net.minecraft.util.math.AxisAlignedBB box = state.getCollisionBoundingBox(world, pos);
        return box == null || box.maxY <= BASE_DEPENDENT_MAX_Y;
    }

    public static boolean tryIlluminateDarkSpot(AutomatonAIContext ctx) {
        EntityAutomaton bot = ctx.getAutomaton();
        WorldServer world = ctx.getWorld();
        if (!bot.onGround || bot.isInWater() || bot.isInLava()) {
            return false;
        }
        BlockPos feet = bot.getPosition();
        if (!world.isBlockLoaded(feet) || feet.getY() <= 1 || feet.getY() >= 254) {
            return false;
        }
        if (world.getLightFromNeighbors(feet) > AUTO_LIGHT_THRESHOLD) {
            return false;
        }
        net.minecraft.block.state.IBlockState feetState = world.getBlockState(feet);
        if (feetState.getMaterial().isLiquid()
                || (!world.isAirBlock(feet) && !feetState.getBlock().isReplaceable(world, feet))) {
            return false;
        }
        BlockPos support = feet.down();
        if (!world.isBlockLoaded(support) || !world.isSideSolid(support, net.minecraft.util.EnumFacing.UP)) {
            return false;
        }
        if (!com.x4yi.automata.compat.ClaimProtectionCompat.canModifyBlock(world, bot, feet)) {
            return false;
        }
        net.minecraft.item.ItemStack torch = extractTorchFromBot(bot, world, feet);
        if (torch.isEmpty() || !(torch.getItem() instanceof net.minecraft.item.ItemBlock itemBlock)) {
            return false;
        }
        net.minecraft.block.Block torchBlock = itemBlock.getBlock();
        int meta = itemBlock.getMetadata(torch.getMetadata());
        net.minecraft.block.state.IBlockState placedState = torchBlock.getStateFromMeta(meta);
        world.setBlockState(feet, placedState, 3);
        com.x4yi.automata.navigation.WorldCacheManager.invalidateBlock(world, feet);
        bot.swingArm(net.minecraft.util.EnumHand.MAIN_HAND);
        world.playSound(
                null, feet,
                torchBlock.getSoundType(placedState, world, feet, bot).getPlaceSound(),
                net.minecraft.util.SoundCategory.BLOCKS, 0.7F, 1.0F);
        return true;
    }

    private static net.minecraft.item.ItemStack extractTorchFromBot(EntityAutomaton bot, WorldServer world, BlockPos feet) {
        net.minecraftforge.items.IItemHandlerModifiable main = bot.getInventory().getMainInventory();
        for (int i = 0; i < main.getSlots(); i++) {
            net.minecraft.item.ItemStack s = main.getStackInSlot(i);
            if (isPlaceableTorchItem(s, world, feet)) {
                return main.extractItem(i, 1, false);
            }
        }
        net.minecraftforge.items.IItemHandlerModifiable bp = bot.getInventory().getBackpackHandler();
        if (bp != null) {
            for (int i = 0; i < bp.getSlots(); i++) {
                net.minecraft.item.ItemStack s = bp.getStackInSlot(i);
                if (isPlaceableTorchItem(s, world, feet)) {
                    return bp.extractItem(i, 1, false);
                }
            }
        }
        return net.minecraft.item.ItemStack.EMPTY;
    }

    private static boolean isPlaceableTorchItem(net.minecraft.item.ItemStack stack, WorldServer world, BlockPos feet) {
        if (!isTorchItem(stack) || !(stack.getItem() instanceof net.minecraft.item.ItemBlock itemBlock)) {
            return false;
        }
        net.minecraft.block.Block block = itemBlock.getBlock();
        net.minecraft.block.state.IBlockState state = block.getStateFromMeta(itemBlock.getMetadata(stack.getMetadata()));
        return state.getCollisionBoundingBox(world, feet) == null && block.canPlaceBlockAt(world, feet);
    }

    public record AreaBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {}
}

