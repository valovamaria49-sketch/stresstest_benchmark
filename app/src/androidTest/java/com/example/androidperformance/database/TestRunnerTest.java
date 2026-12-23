package com.example.androidperformance.database;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.androidperformance.analysis.PerformanceAnalyzer;
import com.example.androidperformance.benchmark.DeviceMonitor;
import com.example.androidperformance.benchmark.MatrixBenchmark;
import com.example.androidperformance.benchmark.TestRunner;
import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.*;

/** Проверяет выполнение вычислений, сохранение серии и работу с показателями Android на устройстве. */
@RunWith(AndroidJUnit4.class)
public class TestRunnerTest {
    /** Имя отдельной базы, создаваемой для инструментальных тестов и удаляемой после каждого теста. */
    private static final String TEST_DB = "runner-test.db";
    private Context context;
    private DatabaseHelper database;
    private DeviceMonitor monitor;
    private PerformanceAnalyzer analyzer;

    /** Перед каждым тестом создаёт отдельную тестовую базу и подготавливает необходимые объекты. */
    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(TEST_DB);
        database = new DatabaseHelper(context, TEST_DB);
        monitor = new DeviceMonitor(context);
        analyzer = new PerformanceAnalyzer();
    }

    /** После каждого теста закрывает и удаляет отдельную тестовую базу. */
    @After
    public void tearDown() {
        database.close();
        context.deleteDatabase(TEST_DB);
    }

    /** Проверяет положительное время замера и одинаковую контрольную сумму при повторных вычислениях. */
    @Test
    public void benchmarkHasPositiveDurationAndDeterministicChecksum() throws Exception {
        MatrixBenchmark benchmark = new MatrixBenchmark();
        Field field = MatrixBenchmark.class.getDeclaredField("checksum");
        field.setAccessible(true);

        assertTrue(benchmark.measure() > 0);
        long checksum = field.getLong(benchmark);
        assertTrue(checksum > 0);
        assertTrue(benchmark.measure() > 0);
        assertEquals(checksum, field.getLong(benchmark));
        MatrixBenchmark other = new MatrixBenchmark();
        assertTrue(other.measure() > 0);
        assertEquals(checksum, field.getLong(other));
    }

    /** Выполняет диагностическую и эталонную серии на Android и проверяет восстановление десяти измерений. */
    @Test
    public void runnerSavesCompleteDiagnosticAndReferenceWithRealAndroidSnapshots() {
        TestRunner runner = new TestRunner(new MatrixBenchmark(), monitor, analyzer, database);

        TestSession diagnostic = runner.run("Diagnostic");
        assertEquals(10, diagnostic.measurements.size());
        assertTrue(diagnostic.medianMs > 0);
        assertNull(diagnostic.normalRefMs);
        assertNull(diagnostic.groupRefMs);
        if ("Stable".equals(diagnostic.conditionStatus)) {
            assertEquals("Insufficient data", diagnostic.result);
        }
        TestSession reference = runner.run("Reference");
        assertEquals(10, reference.measurements.size());
        if ("Stable".equals(reference.conditionStatus)) {
            assertEquals("Reference saved", reference.result);
        }
        assertEquals(2, database.getHistory(MatrixBenchmark.VERSION).size());
        TestSession restored = database.getSessionById(reference.id);
        assertEquals(10, restored.measurements.size());
        for (int i = 0; i < restored.measurements.size(); i++) {
            Measurement measurement = restored.measurements.get(i);
            assertEquals(i + 1, measurement.runNumber);
            assertTrue(measurement.durationNs > 0);
            assertNotNull(measurement.before.thermalStatus);
            assertNotNull(measurement.after.memoryGroup);
        }
    }

    /** Проверяет, что прерывание не сохраняет неполную серию и следующий запуск может завершиться успешно. */
    @Test
    public void interruptLeavesNoPartialSeriesAndAllowsRetry() {
        TestRunner runner = new TestRunner(new MatrixBenchmark(), monitor, analyzer, database);
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> runner.run("Diagnostic"));
        } finally {
            Thread.interrupted();
        }
        assertTrue(database.getHistory(MatrixBenchmark.VERSION).isEmpty());
        assertEquals(10, runner.run("Diagnostic").measurements.size());
        assertEquals(1, database.getHistory(MatrixBenchmark.VERSION).size());
    }

    /** Подготавливает эталоны и проверяет, что диагностика считывает общий и подходящий по условиям эталоны. */
    @Test
    public void diagnosticReadsPreviouslyStoredNormalAndMatchingReferences() {
        DeviceState state = monitor.capture();
        // Для этой проверки эмулятор должен предоставлять известные и стабильные показатели.
        assertNotEquals("Unknown", state.thermalStatus);
        assertNotEquals("Unknown", state.powerSave);
        assertNotEquals("Unknown", state.memoryGroup);
        DeviceState normal = new DeviceState("Normal", "Off", "No", 1_000L, 4_000L, 100L);
        for (int i = 0; i < 10; i++) {
            saveReference(normal, i + 1);
            if (!"Normal".equals(state.thermalStatus) || !"Off".equals(state.powerSave)
                    || !"High".equals(state.memoryGroup)) {
                saveReference(state, i + 1);
            }
        }
        TestSession current = new TestRunner(new MatrixBenchmark(), monitor, analyzer, database).run("Diagnostic");
        assertEquals("Stable", current.conditionStatus);
        assertEquals(100.0, current.normalRefMs, 0);
        assertEquals(100.0, current.groupRefMs, 0);
        assertEquals(10, database.getSessionById(current.id).measurements.size());
    }

    /** Создаёт стабильную эталонную серию для проверки обращения TestRunner к базе. */
    private void saveReference(DeviceState state, long createdAt) {
        TestSession session = new TestSession(createdAt, MatrixBenchmark.VERSION, "Reference");
        for (int i = 1; i <= 10; i++) {
            session.measurements.add(new Measurement(i, 100_000_000, state, state));
        }
        analyzer.summarize(session);
        database.saveSession(session);
    }
}
