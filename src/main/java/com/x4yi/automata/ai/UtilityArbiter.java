package com.x4yi.automata.ai;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import javax.annotation.Nullable;

public final class UtilityArbiter<E extends Enum<E>, S> {

    private final E[] values;
    private final Map<E, ToDoubleFunction<S>> scorers;

    public UtilityArbiter(Class<E> enumType, Map<E, ToDoubleFunction<S>> scorers) {
        this.values = enumType.getEnumConstants();
        this.scorers = new EnumMap<>(enumType);
        this.scorers.putAll(scorers);
    }

    public double score(E candidate, S state) {
        ToDoubleFunction<S> scorer = scorers.get(candidate);
        if (scorer == null) {
            return 0.0D;
        }
        double value = scorer.applyAsDouble(state);
        return Double.isFinite(value) ? value : 0.0D;
    }

    public E selectBest(S state, @Nullable E current, double hysteresisBonus, E fallback) {
        return selectBest(state, current, hysteresisBonus, Double.POSITIVE_INFINITY, fallback);
    }

    public E selectBest(
            S state,
            @Nullable E current,
            double hysteresisBonus,
            double overrideThreshold,
            E fallback) {
        double safeHysteresis = Double.isFinite(hysteresisBonus) ? Math.max(0.0D, hysteresisBonus) : 0.0D;
        boolean checkOverride = Double.isFinite(overrideThreshold);
        boolean hasCriticalOverride = false;
        E bestWithHysteresis = fallback;
        double bestScoreWithHysteresis = -1.0D;
        E bestRaw = fallback;
        double bestScoreRaw = -1.0D;

        for (int i = 0; i < values.length; i++) {
            E candidate = values[i];
            double raw = score(candidate, state);
            if (raw <= 0.0D) {
                continue;
            }
            if (checkOverride && raw >= overrideThreshold) {
                hasCriticalOverride = true;
            }
            if (raw > bestScoreRaw) {
                bestScoreRaw = raw;
                bestRaw = candidate;
            }
            double effective = (candidate == current) ? raw + safeHysteresis : raw;
            if (effective > bestScoreWithHysteresis) {
                bestScoreWithHysteresis = effective;
                bestWithHysteresis = candidate;
            }
        }
        return hasCriticalOverride ? bestRaw : bestWithHysteresis;
    }
}
