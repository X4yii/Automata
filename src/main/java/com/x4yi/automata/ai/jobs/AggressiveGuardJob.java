package com.x4yi.automata.ai.jobs;

import net.minecraft.util.ResourceLocation;

import com.x4yi.automata.api.AutomatonBuiltInJobs;

public class AggressiveGuardJob extends GuardJob {

    @Override
    protected boolean isAggressive() {
        return true;
    }

    @Override
    public ResourceLocation getJobId() {
        return AutomatonBuiltInJobs.AGGRESSIVE_GUARD;
    }
}
