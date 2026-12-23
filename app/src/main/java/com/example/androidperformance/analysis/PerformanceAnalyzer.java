package com.example.androidperformance.analysis;

import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** Обобщает измерения серии и сравнивает её с эталонами с учётом медианы и разброса данных. */
public final class PerformanceAnalyzer {
    /** Минимум стабильных эталонных серий, необходимых для вычисления одного эталона. */
    private static final int MIN_REFERENCE_SESSIONS = 10;
    /** Минимальный допуск относительно медианы эталонов: 0.20 соответствует 20%. */
    private static final double MIN_SLOWDOWN_FRACTION = 0.20;
    /** Множитель медианного абсолютного отклонения при расчёте допустимой верхней границы. */
    private static final double MAD_MULTIPLIER = 3.0;
    /** Количество последовательных необычных диагностик в одинаковых условиях для устойчивого замедления. */
    public static final int PERSISTENT_RUNS = 3;

    /** Вычисляет медиану времени и доступной памяти, объединяет категории по всем снимкам и определяет стабильность условий. Результат записывается в переданную серию. */
    public void summarize(TestSession session) {
        if (session.measurements.isEmpty()) {
            throw new IllegalArgumentException("Cannot summarize an empty series");
        }

        List<Double> times = new ArrayList<>();
        List<DeviceState> states = new ArrayList<>();
        List<Long> availableMemory = new ArrayList<>();
        session.totalRamBytes = null;
        for (Measurement measurement : session.measurements) {
            times.add(measurement.durationNs / 1_000_000.0);
            states.add(measurement.before);
            states.add(measurement.after);
        }
        for (DeviceState state : states) {
            if (state.availableRamBytes != null && state.availableRamBytes >= 0) {
                availableMemory.add(state.availableRamBytes);
            }
            if (session.totalRamBytes == null && state.totalRamBytes != null && state.totalRamBytes > 0) {
                session.totalRamBytes = state.totalRamBytes;
            }
        }

        session.medianMs = median(times);
        session.medianRamBytes = medianRam(availableMemory);
        session.thermalStatus = aggregate(states, state -> state.thermalStatus);
        session.powerSave = aggregate(states, state -> state.powerSave);
        session.memoryGroup = aggregate(states, state -> state.memoryGroup);
        session.normalRefMs = null;
        session.groupRefMs = null;

        if ("Unknown".equals(session.thermalStatus) || "Unknown".equals(session.powerSave)
                || "Unknown".equals(session.memoryGroup)) {
            session.conditionStatus = "Unknown";
            session.result = "Unknown conditions";
        } else if ("Mixed".equals(session.thermalStatus) || "Mixed".equals(session.powerSave)
                || "Mixed".equals(session.memoryGroup)) {
            session.conditionStatus = "Changed";
            session.result = "Changed conditions";
        } else {
            session.conditionStatus = "Stable";
            session.result = "Reference".equals(session.mode) ? "Reference saved" : "Insufficient data";
        }
    }

    /** Для стабильной диагностики вычисляет доступные эталоны, проверяет достаточность выборок и сравнивает медиану серии с допустимыми границами. */
    public void analyze(TestSession session, List<Double> normal, List<Double> similar,
                        List<TestSession> recent) {
        if (!"Diagnostic".equals(session.mode) || !"Stable".equals(session.conditionStatus)) {
            return;
        }

        session.normalRefMs = normal.size() >= MIN_REFERENCE_SESSIONS ? median(normal) : null;
        session.groupRefMs = similar.size() >= MIN_REFERENCE_SESSIONS ? median(similar) : null;

        if (session.normalRefMs == null || session.groupRefMs == null) {
            session.result = "Insufficient data";
        } else if (session.medianMs > upperLimit(similar)) {
            session.result = isPersistent(session, recent) ? "Persistent slowdown" : "Unusual slowdown";
        } else if (session.medianMs > upperLimit(normal)) {
            session.result = "Expected slowdown";
        } else {
            session.result = "Normal";
        }
    }

    /** Объединяет одну характеристику всех снимков. Unknown имеет приоритет, Mixed обозначает разные известные значения. */
    private String aggregate(List<DeviceState> states, Function<DeviceState, String> category) {
        String first = category.apply(states.get(0));
        boolean different = false;
        for (DeviceState state : states) {
            String value = category.apply(state);
            if ("Unknown".equals(value)) {
                return "Unknown";
            }
            if (!first.equals(value)) {
                different = true;
            }
        }
        return different ? "Mixed" : first;
    }

    /** Сортирует копию непустого списка и возвращает центральное значение или среднее двух центральных. */
    private double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return (sorted.get(middle - 1) + sorted.get(middle)) / 2.0;
    }

    /** Возвращает медиану известных значений памяти в байтах, округляя вниз при чётном количестве. Для пустого списка возвращает null. */
    private Long medianRam(List<Long> values) {
        if (values.isEmpty()) {
            return null;
        }
        Collections.sort(values);
        int middle = values.size() / 2;
        if (values.size() % 2 == 1) {
            return values.get(middle);
        }
        long lower = values.get(middle - 1);
        return lower + (values.get(middle) - lower) / 2;
    }

    /** Вычисляет медианное абсолютное отклонение значений от их медианы для оценки разброса. */
    private double mad(List<Double> values) {
        double center = median(values);
        List<Double> deviations = new ArrayList<>();
        for (double value : values) {
            deviations.add(Math.abs(value - center));
        }
        return median(deviations);
    }

    /** Вычисляет границу медиана + максимум из 20% медианы и трёх MAD. Значения выше границы считаются необычными. */
    private double upperLimit(List<Double> values) {
        double center = median(values);
        return center + Math.max(MIN_SLOWDOWN_FRACTION * center, MAD_MULTIPLIER * mad(values));
    }

    /** Проверяет версию теста и точное совпадение теплового статуса, энергосбережения и категории RAM со стабильной предыдущей серией. */
    private boolean hasSameConditions(TestSession a, TestSession b) {
        return a.benchmarkVersion == b.benchmarkVersion
                && "Stable".equals(b.conditionStatus)
                && a.thermalStatus.equals(b.thermalStatus)
                && a.powerSave.equals(b.powerSave)
                && a.memoryGroup.equals(b.memoryGroup);
    }

    /** Проверяет две непосредственно предыдущие диагностики. Обе должны иметь те же стабильные условия и результат необычного или устойчивого замедления. */
    private boolean isPersistent(TestSession session, List<TestSession> recent) {
        if (recent.size() < PERSISTENT_RUNS - 1) {
            return false;
        }
        for (int i = 0; i < PERSISTENT_RUNS - 1; i++) {
            TestSession previous = recent.get(i);
            if (!"Diagnostic".equals(previous.mode) || !hasSameConditions(session, previous)
                    || !("Unusual slowdown".equals(previous.result)
                    || "Persistent slowdown".equals(previous.result))) {
                return false;
            }
        }
        return true;
    }
}
