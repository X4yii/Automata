package com.x4yi.automata.item;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

public final class StaffInstruction {

    public static final int MAX_INSTRUCTIONS = 8;
    public static final int AMOUNT_ALL = 0;

    private static final String NBT_LIST = "TempInstructions";
    private static final String NBT_ACTIVE_ID = "ActiveInstructionId";
    private static final String NBT_NEXT_ID = "NextInstructionId";

    private static final String NBT_ID = "Id";
    private static final String NBT_TYPE = "Type";
    private static final String NBT_ITEM = "Item";
    private static final String NBT_AMOUNT = "Amount";
    private static final String NBT_MATCH_META = "MatchMeta";
    private static final String NBT_DROP_ALL = "DropAll";
    private static final String NBT_SQUAD = "Squad";

    public enum Type {
        DELIVER_ITEM("deliver_item", "gui.automata.staff.instr.deliver_item"),
        DROP_LOOT("drop_loot", "gui.automata.staff.instr.drop_loot"),
        CALL_NEARBY("call_nearby", "gui.automata.staff.instr.call_nearby"),
        MINE_VEIN("mine_vein", "gui.automata.staff.instr.mine_vein"),
        STRIP_MINE("strip_mine", "gui.automata.staff.instr.strip_mine");

        private final String id;
        private final String langKey;

        Type(String id, String langKey) {
            this.id = id;
            this.langKey = langKey;
        }

        public String getId() {
            return id;
        }

        public String getLangKey() {
            return langKey;
        }

        public ItemStack createIconStack() {
            return switch (this) {
                case DELIVER_ITEM -> new ItemStack(Items.CHEST_MINECART);
                case DROP_LOOT -> new ItemStack(Blocks.HOPPER);
                case CALL_NEARBY -> new ItemStack(Items.COMPASS);
                case MINE_VEIN -> new ItemStack(Items.DIAMOND_PICKAXE);
                case STRIP_MINE -> new ItemStack(Items.IRON_PICKAXE);
            };
        }

        public static Type fromId(@Nullable String raw) {
            if (raw == null || raw.isEmpty()) {
                return DELIVER_ITEM;
            }
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            for (Type type : values()) {
                if (type.id.equals(norm) || type.name().equalsIgnoreCase(norm)) {
                    return type;
                }
            }
            return DELIVER_ITEM;
        }
    }

    private final int id;
    private final Type type;
    private final ItemStack templateItem;
    private final int amount;
    private final boolean matchMeta;
    private final boolean dropAllExceptEquipped;
    private final String squadFilter;

    public StaffInstruction(
            int id,
            Type type,
            @Nullable ItemStack templateItem,
            int amount,
            boolean matchMeta,
            boolean dropAllExceptEquipped,
            @Nullable String squadFilter) {
        this.id = Math.max(1, id);
        this.type = type == null ? Type.DELIVER_ITEM : type;
        if (templateItem == null || templateItem.isEmpty()) {
            this.templateItem = ItemStack.EMPTY;
        } else {
            this.templateItem = new ItemStack(templateItem.getItem(), 1, templateItem.getMetadata());
        }
        this.amount = Math.max(AMOUNT_ALL, Math.min(2304, amount));
        this.matchMeta = matchMeta;
        this.dropAllExceptEquipped = dropAllExceptEquipped;
        this.squadFilter = normalizeSquad(squadFilter);
    }

    public int getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public ItemStack getTemplateItem() {
        return templateItem.isEmpty() ? ItemStack.EMPTY : templateItem.copy();
    }

    public int getAmount() {
        return amount;
    }

    public boolean isMatchMeta() {
        return matchMeta;
    }

    public boolean isDropAllExceptEquipped() {
        return dropAllExceptEquipped;
    }

    public String getSquadFilter() {
        return squadFilter;
    }

    public ItemStack getDisplayIcon() {
        if (type == Type.DELIVER_ITEM && !templateItem.isEmpty()) {
            return templateItem.copy();
        }
        return type.createIconStack();
    }

    public boolean matchesItemStack(ItemStack candidate) {
        if (candidate.isEmpty() || templateItem.isEmpty()) {
            return false;
        }
        if (candidate.getItem() != templateItem.getItem()) {
            return false;
        }
        if (!matchMeta) {
            return true;
        }
        return candidate.getMetadata() == templateItem.getMetadata();
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger(NBT_ID, id);
        tag.setString(NBT_TYPE, type.getId());
        if (!templateItem.isEmpty()) {
            tag.setTag(NBT_ITEM, templateItem.writeToNBT(new NBTTagCompound()));
        }
        tag.setInteger(NBT_AMOUNT, amount);
        tag.setBoolean(NBT_MATCH_META, matchMeta);
        tag.setBoolean(NBT_DROP_ALL, dropAllExceptEquipped);
        if (!squadFilter.isEmpty()) {
            tag.setString(NBT_SQUAD, squadFilter);
        }
        return tag;
    }

    @Nullable
    public static StaffInstruction readFromNBT(@Nullable NBTTagCompound tag) {
        if (tag == null || !tag.hasKey(NBT_TYPE)) {
            return null;
        }
        int id = tag.getInteger(NBT_ID);
        Type type = Type.fromId(tag.getString(NBT_TYPE));
        ItemStack template = tag.hasKey(NBT_ITEM, Constants.NBT.TAG_COMPOUND)
                ? new ItemStack(tag.getCompoundTag(NBT_ITEM))
                : ItemStack.EMPTY;
        int amount = tag.getInteger(NBT_AMOUNT);
        boolean matchMeta = !tag.hasKey(NBT_MATCH_META) || tag.getBoolean(NBT_MATCH_META);
        boolean dropAll = tag.getBoolean(NBT_DROP_ALL);
        String squad = tag.getString(NBT_SQUAD);
        return new StaffInstruction(id, type, template, amount, matchMeta, dropAll, squad);
    }

    public static List<StaffInstruction> loadList(ItemStack staffStack) {
        if (staffStack.isEmpty() || !staffStack.hasTagCompound()) {
            return Collections.emptyList();
        }
        NBTTagCompound tag = staffStack.getTagCompound();
        if (tag == null || !tag.hasKey(NBT_LIST, Constants.NBT.TAG_LIST)) {
            return Collections.emptyList();
        }
        NBTTagList list = tag.getTagList(NBT_LIST, Constants.NBT.TAG_COMPOUND);
        List<StaffInstruction> out = new ArrayList<>();
        for (int i = 0; i < list.tagCount() && out.size() < MAX_INSTRUCTIONS; i++) {
            StaffInstruction parsed = readFromNBT(list.getCompoundTagAt(i));
            if (parsed != null) {
                out.add(parsed);
            }
        }
        return out;
    }

    public static void saveList(ItemStack staffStack, List<StaffInstruction> instructions) {
        if (staffStack.isEmpty()) {
            return;
        }
        NBTTagCompound tag = ensureTag(staffStack);
        NBTTagList list = new NBTTagList();
        int count = 0;
        for (StaffInstruction instr : instructions) {
            if (instr == null || count >= MAX_INSTRUCTIONS) {
                break;
            }
            list.appendTag(instr.writeToNBT());
            count++;
        }
        tag.setTag(NBT_LIST, list);
    }

    public static StaffInstruction addAndActivate(
            ItemStack staffStack,
            Type type,
            @Nullable ItemStack templateItem,
            int amount,
            boolean matchMeta,
            boolean dropAllExceptEquipped,
            @Nullable String squadFilter) {
        NBTTagCompound tag = ensureTag(staffStack);
        int nextId = Math.max(1, tag.getInteger(NBT_NEXT_ID) + 1);
        tag.setInteger(NBT_NEXT_ID, nextId);
        List<StaffInstruction> current = new ArrayList<>(loadList(staffStack));
        while (current.size() >= MAX_INSTRUCTIONS) {
            current.remove(0);
        }
        StaffInstruction created = new StaffInstruction(
                nextId, type, templateItem, amount, matchMeta, dropAllExceptEquipped, squadFilter);
        current.add(created);
        saveList(staffStack, current);
        setActiveInstructionId(staffStack, created.getId());
        return created;
    }

    public static void deleteInstruction(ItemStack staffStack, int instructionId) {
        List<StaffInstruction> current = new ArrayList<>(loadList(staffStack));
        current.removeIf(i -> i.getId() == instructionId);
        saveList(staffStack, current);
        if (getActiveInstructionId(staffStack) == instructionId) {
            clearActiveInstruction(staffStack);
        }
    }

    public static int getActiveInstructionId(ItemStack staffStack) {
        if (staffStack.isEmpty() || !staffStack.hasTagCompound()) {
            return 0;
        }
        NBTTagCompound tag = staffStack.getTagCompound();
        return tag == null ? 0 : tag.getInteger(NBT_ACTIVE_ID);
    }

    public static void setActiveInstructionId(ItemStack staffStack, int instructionId) {
        if (staffStack.isEmpty()) {
            return;
        }
        NBTTagCompound tag = ensureTag(staffStack);
        if (instructionId <= 0) {
            tag.removeTag(NBT_ACTIVE_ID);
        } else {
            tag.setInteger(NBT_ACTIVE_ID, instructionId);
        }
    }

    public static void clearActiveInstruction(ItemStack staffStack) {
        setActiveInstructionId(staffStack, 0);
    }

    @Nullable
    public static StaffInstruction getActiveInstruction(ItemStack staffStack) {
        int activeId = getActiveInstructionId(staffStack);
        if (activeId <= 0) {
            return null;
        }
        for (StaffInstruction instr : loadList(staffStack)) {
            if (instr.getId() == activeId) {
                return instr;
            }
        }
        return null;
    }

    private static NBTTagCompound ensureTag(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        return tag;
    }

    private static String normalizeSquad(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        return trimmed.length() > 32 ? trimmed.substring(0, 32) : trimmed;
    }
}
