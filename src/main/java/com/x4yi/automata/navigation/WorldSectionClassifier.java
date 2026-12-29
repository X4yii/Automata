package com.x4yi.automata.navigation;

import java.util.Arrays;

import javax.annotation.Nullable;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.ListenerList;

import com.x4yi.automata.api.event.PathCellClassifyEvent;
import com.x4yi.automata.movement.CellClassifier;

final class WorldSectionClassifier {

    static final int SECTION_VOLUME = 4096;
    static final int SECTIONS_PER_CHUNK = 16;
    static final byte[] EMPTY_SECTION = new byte[SECTION_VOLUME];
    static final byte[] SOLID_SECTION = createUniformSection(BlockCellType.SOLID);
    static final byte[] WATER_SECTION = createUniformSection(BlockCellType.WATER);

    private WorldSectionClassifier() {}

    private static byte[] createUniformSection(byte cellType) {
        byte[] arr = new byte[SECTION_VOLUME];
        Arrays.fill(arr, cellType);
        return arr;
    }

    static byte[] deduplicateUniformSection(byte[] cells) {
        if (cells == null || cells.length != SECTION_VOLUME) {
            return cells;
        }
        byte first = cells[0];
        if (first != BlockCellType.AIR && first != BlockCellType.SOLID && first != BlockCellType.WATER) {
            return cells;
        }
        for (int i = 1; i < SECTION_VOLUME; i++) {
            if (cells[i] != first) {
                return cells;
            }
        }
        if (first == BlockCellType.AIR) {
            return EMPTY_SECTION;
        }
        return first == BlockCellType.SOLID ? SOLID_SECTION : WATER_SECTION;
    }

    static boolean isSharedUniform(byte[] cells) {
        return cells == EMPTY_SECTION || cells == SOLID_SECTION || cells == WATER_SECTION;
    }

    static byte[] snapshotSection(World world, Chunk chunk, int sectionY) {
        ExtendedBlockStorage storage = chunk.getBlockStorageArray()[sectionY];
        if (storage == null || storage.isEmpty()) {
            return EMPTY_SECTION;
        }
        byte[] cells = new byte[SECTION_VOLUME];
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();
        int baseX = chunk.x << 4;
        int baseY = sectionY << 4;
        int baseZ = chunk.z << 4;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    IBlockState state = storage.get(x, y, z);
                    mutablePos.setPos(baseX + x, baseY + y, baseZ + z);
                    cells[index(x, y, z)] = classifyBlock(world, mutablePos, state);
                }
            }
        }
        return deduplicateUniformSection(cells);
    }

    static byte classifyBlock(World world, BlockPos pos, IBlockState state) {
        byte base = CellClassifier.classify(world, pos, state);
        if (ClassifyListenerCheck.hasListeners()) {
            PathCellClassifyEvent event = new PathCellClassifyEvent(world, pos, state, base);
            MinecraftForge.EVENT_BUS.post(event);
            return event.getCellType();
        }
        return base;
    }

    static byte classifyCollisionBox(@Nullable AxisAlignedBB box) {
        return CellClassifier.classifyCollisionBox(box);
    }

    static int index(int x, int y, int z) {
        return (y << 8) | (z << 4) | x;
    }

    private static final class ClassifyListenerCheck {
        private static final ListenerList LISTENER_LIST =
                new PathCellClassifyEvent(null, BlockPos.ORIGIN, null, (byte) 0).getListenerList();

        static boolean hasListeners() {
            return LISTENER_LIST.getListeners(0).length > 0;
        }
    }
}
