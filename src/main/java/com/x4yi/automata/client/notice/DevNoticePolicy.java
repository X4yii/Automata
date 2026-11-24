package com.x4yi.automata.client.notice;

import javax.annotation.Nullable;

public final class DevNoticePolicy {

    private DevNoticePolicy() {}

    public static String normalizeVersion(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim();
    }

    public static boolean shouldShowNotice(
            @Nullable String dismissedVersion,
            @Nullable String currentVersion,
            boolean dismissedThisSession) {
        if (dismissedThisSession) {
            return false;
        }
        String current = normalizeVersion(currentVersion);
        if (current.isEmpty()) {
            return false;
        }
        String dismissed = normalizeVersion(dismissedVersion);
        return !current.equalsIgnoreCase(dismissed);
    }
}
