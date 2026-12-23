package com.example.androidperformance.analysis;

import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/** Проверяет статистические расчёты и правила определения результата серии. */
public class PerformanceAnalyzerTest {
    private final PerformanceAnalyzer analyzer = new PerformanceAnalyzer();
    private final DeviceState normal = new DeviceState("Normal", "Off", "No", 1_000L, 4_000L, 100L);
    private final DeviceState severe = new DeviceState("Severe", "On", "No", 200L, 4_000L, 100L);

    /** Проверяет медиану времени и памяти на десяти измерениях с двадцатью снимками. */
    @Test
    public void summarizesTenUnsortedDurationsAndTwentyMemoryValues() {
        TestSession session = new TestSession(1, 1, "Reference");
        int[] times = {10, 1, 9, 2, 8, 3, 7, 4, 6, 5};
        for (int i = 0; i < times.length; i++) {
            DeviceState before = new DeviceState("Normal", "Off", "No", 1_000L + i * 2, 4_000L, 100L);
            DeviceState after = new DeviceState("Normal", "Off", "No", 1_001L + i * 2, 4_000L, 100L);
            session.measurements.add(new Measurement(i + 1, times[i] * 1_000_000L, before, after));
        }
        analyzer.summarize(session);
        assertEquals(5.5, session.medianMs, 0);
        assertEquals(Long.valueOf(1_009), session.medianRamBytes);
        assertEquals(Long.valueOf(4_000), session.totalRamBytes);
        assertEquals("Stable", session.conditionStatus);
        assertEquals("Reference saved", session.result);
        assertNull(session.normalRefMs);
        assertNull(session.groupRefMs);
    }

    /** Проверяет обнаружение изменения условий даже в последнем снимке серии. */
    @Test
    public void detectsChangedValuesEvenInLastSnapshot() {
        TestSession session = series("Reference", 100, normal);
        session.measurements.set(9, new Measurement(10, 100_000_000, normal, severe));
        analyzer.summarize(session);
        assertEquals("Changed", session.conditionStatus);
        assertEquals("Mixed", session.thermalStatus);
        assertEquals("Mixed", session.powerSave);
        assertEquals("Mixed", session.memoryGroup);
        assertEquals("Changed conditions", session.result);
    }

    /** Проверяет приоритет Unknown над Changed и вычисление медианы по известным значениям памяти. */
    @Test
    public void unknownHasPriorityOverChangeAndPreservesKnownMemory() {
        TestSession session = series("Diagnostic", 100, normal);
        DeviceState unknown = new DeviceState("Unknown", "Off", "Unknown", null, null, null);
        session.measurements.set(9, new Measurement(10, 100_000_000, severe, unknown));
        analyzer.summarize(session);
        analyzer.analyze(session, references(100), references(100), Collections.emptyList());
        assertEquals("Unknown", session.conditionStatus);
        assertEquals("Unknown", session.thermalStatus);
        assertEquals("Mixed", session.powerSave);
        assertEquals("Unknown", session.memoryGroup);
        assertEquals(Long.valueOf(1_000), session.medianRamBytes);
        assertEquals("Unknown conditions", session.result);
        assertNull(session.normalRefMs);
        assertNull(session.groupRefMs);
    }

    /** Проверяет независимое сохранение эталонов только при достаточном количестве серий в каждой группе. */
    @Test
    public void retainsOnlySufficientReferenceSets() {
        TestSession session = series("Diagnostic", 140, severe);
        analyzer.analyze(session, references(100), Collections.nCopies(9, 130.0), Collections.emptyList());
        assertEquals("Insufficient data", session.result);
        assertEquals(100.0, session.normalRefMs, 0);
        assertNull(session.groupRefMs);
        analyzer.analyze(session, Collections.emptyList(), references(130), Collections.emptyList());
        assertNull(session.normalRefMs);
        assertEquals(130.0, session.groupRefMs, 0);
        assertEquals("Insufficient data", session.result);
    }

    /** Проверяет приоритет границ общего и аналогичного эталонов и обработку равенства границе. */
    @Test
    public void comparesBothLimitsAndTreatsEqualityAsAllowed() {
        assertResult("Normal", 120, references(100), references(130));
        assertResult("Expected slowdown", 135, references(100), references(130));
        assertResult("Expected slowdown", 156, references(100), references(130));
        assertResult("Unusual slowdown", 157, references(100), references(130));
        // Превышение границы похожих условий имеет приоритет над общей границей.
        assertResult("Unusual slowdown", 125, references(150), references(100));
    }

    /** Проверяет использование трёх MAD, когда разброс превышает 20% медианы. */
    @Test
    public void usesMadWhenDispersionIsGreaterThanTwentyPercent() {
        List<Double> variable = Arrays.asList(70., 70., 70., 70., 100., 100., 130., 130., 130., 130.);
        assertResult("Normal", 190, variable, variable);
        assertResult("Unusual slowdown", 191, variable, variable);
    }

    /** Проверяет правило устойчивого замедления и случаи, прерывающие последовательность. */
    @Test
    public void requiresTwoImmediatelyPreviousDiagnosticsWithSameConditions() {
        TestSession current = series("Diagnostic", 180, severe);
        TestSession first = series("Diagnostic", 180, severe);
        first.result = "Unusual slowdown";
        TestSession second = series("Diagnostic", 180, severe);
        second.result = "Persistent slowdown";

        analyzer.analyze(current, references(100), references(130), Arrays.asList(second, first));
        assertEquals("Persistent slowdown", current.result);

        analyzer.analyze(current, references(100), references(130), Collections.singletonList(first));
        assertEquals("Unusual slowdown", current.result);
        second.result = "Normal";
        analyzer.analyze(current, references(100), references(130), Arrays.asList(second, first));
        assertEquals("Unusual slowdown", current.result);
        second.result = "Unusual slowdown";
        second.conditionStatus = "Changed";
        analyzer.analyze(current, references(100), references(130), Arrays.asList(second, first));
        assertEquals("Unusual slowdown", current.result);
        second.conditionStatus = "Stable";
        second.powerSave = "Off";
        analyzer.analyze(current, references(100), references(130), Arrays.asList(second, first));
        assertEquals("Unusual slowdown", current.result);
    }

    /** Проверяет, что эталонная серия сохраняется без диагностического сравнения. */
    @Test
    public void referenceSeriesIsNeverDiagnosed() {
        TestSession session = series("Reference", 500, normal);
        analyzer.analyze(session, references(100), references(100), Collections.emptyList());
        assertEquals("Reference saved", session.result);
        assertNull(session.normalRefMs);
        assertNull(session.groupRefMs);
    }

    /** Создаёт тестовую серию из десяти одинаковых измерений и вычисляет её сводные показатели. */
    private TestSession series(String mode, int ms, DeviceState state) {
        TestSession session = new TestSession(1, 1, mode);
        for (int i = 1; i <= 10; i++) {
            session.measurements.add(new Measurement(i, ms * 1_000_000L, state, state));
        }
        analyzer.summarize(session);
        return session;
    }

    /** Создаёт список из десяти одинаковых эталонных времён для тестов анализатора. */
    private List<Double> references(double ms) {
        return Collections.nCopies(10, ms);
    }

    /** Создаёт диагностическую серию, запускает анализ и сравнивает результат с ожидаемым. */
    private void assertResult(String result, int ms, List<Double> normal, List<Double> similar) {
        TestSession session = series("Diagnostic", ms, severe);
        analyzer.analyze(session, normal, similar, Collections.emptyList());
        assertEquals(result, session.result);
    }
}
