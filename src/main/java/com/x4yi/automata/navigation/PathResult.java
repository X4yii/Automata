
package com.x4yi.automata.navigation;

public final class PathResult {

    public enum Status {
        FOUND,
        EXHAUSTED,
        BUDGET_HIT,
        CANCELLED
    }

    public static final PathResult EMPTY = new PathResult(new long[0], new byte[0], false, 0, 0L, Status.EXHAUSTED);
    public static final PathResult CANCELLED_EMPTY = new PathResult(new long[0], new byte[0], false, 0, 0L, Status.CANCELLED);

    private final long[] packedSteps;
    private final byte[] stepActions;
    private final boolean complete;
    private final int expandedNodes;
    private final long elapsedNanos;
    private final int requiredScaffoldBlocks;
    private final Status status;

    public PathResult(
            long[] packedSteps,
            byte[] stepActions,
            boolean complete,
            int expandedNodes,
            long elapsedNanos) {
        this(packedSteps, stepActions, complete, expandedNodes, elapsedNanos, complete ? Status.FOUND : Status.EXHAUSTED);
    }

    public PathResult(
            long[] packedSteps,
            byte[] stepActions,
            boolean complete,
            int expandedNodes,
            long elapsedNanos,
            Status status) {
        this.packedSteps = packedSteps;
        this.stepActions = stepActions;
        this.complete = complete;
        this.expandedNodes = expandedNodes;
        this.elapsedNanos = elapsedNanos;
        this.status = status != null ? status : (complete ? Status.FOUND : Status.EXHAUSTED);
        int scaffolds = 0;
        if (stepActions != null) {
            for (int i = 0; i < stepActions.length; i++) {
                scaffolds += PathNodeAction.scaffoldBlocksForAction(stepActions[i]);
            }
        }
        this.requiredScaffoldBlocks = scaffolds;
    }

    public boolean isEmpty() {
        return packedSteps.length == 0;
    }

    public int length() {
        return packedSteps.length;
    }

    public long getStep(int index) {
        return packedSteps[index];
    }

    public byte getAction(int index) {
        return stepActions[index];
    }

    public boolean isComplete() {
        return complete;
    }

    public Status getStatus() {
        return status;
    }

    public boolean containsTerrainEdits() {
        if (stepActions == null) {
            return false;
        }
        for (int i = 0; i < stepActions.length; i++) {
            if (PathNodeAction.isTerrainEdit(stepActions[i])) {
                return true;
            }
        }
        return false;
    }

    public boolean containsParkour() {
        if (stepActions == null) {
            return false;
        }
        for (int i = 0; i < stepActions.length; i++) {
            if (stepActions[i] == PathNodeAction.SPRINT_JUMP) {
                return true;
            }
        }
        return false;
    }

    public boolean containsFlight() {
        if (stepActions == null) {
            return false;
        }
        for (int i = 0; i < stepActions.length; i++) {
            if (stepActions[i] == PathNodeAction.FLY || stepActions[i] == PathNodeAction.GLIDE_DOWN) {
                return true;
            }
        }
        return false;
    }

    public int getExpandedNodes() {
        return expandedNodes;
    }

    public long getElapsedNanos() {
        return elapsedNanos;
    }

    public int getRequiredScaffoldBlocks() {
        return requiredScaffoldBlocks;
    }
}

