package com.x4yi.automata.client.gui;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public record StaffRosterEntry(
        int entityId,
        String name,
        String jobId,
        String squad,
        float health,
        float maxHealth,
        boolean downed,
        int distanceBlocks,
        boolean following,
        boolean bound) {

    public float healthFraction() {
        return maxHealth > 0.0F ? Math.max(0.0F, Math.min(1.0F, health / maxHealth)) : 0.0F;
    }

    public String shortJobLabel() {
        if (jobId == null || jobId.isEmpty()) {
            return "idle";
        }
        int colon = jobId.indexOf(':');
        return colon >= 0 ? jobId.substring(colon + 1) : jobId;
    }

    public static StaffRosterEntry fromNbt(NBTTagCompound tag) {
        return new StaffRosterEntry(
                tag.getInteger("id"),
                tag.getString("name"),
                tag.getString("job"),
                tag.getString("squad"),
                tag.getFloat("hp"),
                Math.max(1.0F, tag.getFloat("maxHp")),
                tag.getBoolean("downed"),
                tag.getInteger("dist"),
                tag.getBoolean("follow"),
                tag.getBoolean("bound"));
    }
}
