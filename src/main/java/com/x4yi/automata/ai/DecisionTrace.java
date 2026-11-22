package com.x4yi.automata.ai;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraftforge.common.util.Constants;

public final class DecisionTrace {

    public static final int DEFAULT_CAPACITY = 32;
    public static final long DEDUP_WINDOW_TICKS = 10L;

    private final long[] ticks;
    private final String[] categories;
    private final String[] details;
    private int head;
    private int size;
    private String lastCategory = "";
    private String lastDetail = "";
    private long lastTick;
    private boolean hasLast;

    public DecisionTrace() {
        this(DEFAULT_CAPACITY);
    }

    public DecisionTrace(int capacity) {
        int cap = Math.max(4, capacity);
        this.ticks = new long[cap];
        this.categories = new String[cap];
        this.details = new String[cap];
    }

    public void record(long tick, String category, String detail) {
        if (category == null || detail == null) {
            return;
        }
        if (hasLast
                && category.equals(lastCategory)
                && detail.equals(lastDetail)
                && tick >= lastTick
                && (tick - lastTick) < DEDUP_WINDOW_TICKS) {
            return;
        }
        lastCategory = category;
        lastDetail = detail;
        lastTick = tick;
        hasLast = true;

        ticks[head] = tick;
        categories[head] = category;
        details[head] = detail;
        head = (head + 1) % ticks.length;
        if (size < ticks.length) {
            size++;
        }
    }

    public List<String> snapshotRecent(int maxLines) {
        if (size == 0 || maxLines <= 0) {
            return Collections.emptyList();
        }
        int count = Math.min(size, maxLines);
        List<String> out = new ArrayList<>(count);
        int cap = ticks.length;
        int start = (head - count + cap) % cap;
        for (int i = 0; i < count; i++) {
            int idx = (start + i) % cap;
            out.add("[" + ticks[idx] + "] " + categories[idx] + ": " + details[idx]);
        }
        return out;
    }

    public void writeToNbt(NBTTagCompound tag, String key, int maxLines) {
        NBTTagList list = new NBTTagList();
        for (String line : snapshotRecent(maxLines)) {
            list.appendTag(new NBTTagString(line));
        }
        tag.setTag(key, list);
    }

    public static List<String> readFromNbt(NBTTagCompound tag, String key) {
        if (tag == null || !tag.hasKey(key, Constants.NBT.TAG_LIST)) {
            return Collections.emptyList();
        }
        NBTTagList list = tag.getTagList(key, Constants.NBT.TAG_STRING);
        List<String> out = new ArrayList<>(list.tagCount());
        for (int i = 0; i < list.tagCount(); i++) {
            out.add(list.getStringTagAt(i));
        }
        return out;
    }

    public void clear() {
        Arrays.fill(categories, null);
        Arrays.fill(details, null);
        head = 0;
        size = 0;
        lastCategory = "";
        lastDetail = "";
        lastTick = 0L;
        hasLast = false;
    }
}
