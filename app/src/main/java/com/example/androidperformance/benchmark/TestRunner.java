package com.example.androidperformance.benchmark;

import com.example.androidperformance.analysis.PerformanceAnalyzer;
import com.example.androidperformance.database.DatabaseHelper;
import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.locks.ReentrantLock;

/** Организует выполнение серии в фоновом потоке, сбор снимков, анализ и сохранение результата. */
public final class TestRunner {
    /** Число измерений в одной полностью завершённой серии. */
    public static final int REPEAT_COUNT = 10;
    /** Общая блокировка, исключающая одновременное выполнение серий внутри процесса приложения. */
    private static final ReentrantLock RUN_LOCK = new ReentrantLock();

    private final MatrixBenchmark benchmark;
    private final DeviceMonitor monitor;
    private final PerformanceAnalyzer analyzer;
    private final DatabaseHelper database;

    /** Получает готовые объекты нагрузки, системного мониторинга, анализатора и базы данных для проведения серии. */
    public TestRunner(MatrixBenchmark benchmark, DeviceMonitor monitor,
                      PerformanceAnalyzer analyzer, DatabaseHelper database) {
        this.benchmark = benchmark;
        this.monitor = monitor;
        this.analyzer = analyzer;
        this.database = database;
    }

    /** Принимает режим Reference или Diagnostic, собирает десять измерений, анализирует и атомарно сохраняет серию. Блокировка предотвращает параллельные серии. */
    public TestSession run(String mode) {
        if (!"Reference".equals(mode) && !"Diagnostic".equals(mode)) {
            throw new IllegalArgumentException("Unknown test mode");
        }
        if (!RUN_LOCK.tryLock()) {
            throw new IllegalStateException("Другая серия ещё выполняется. Повторите запуск.");
        }
        try {
            TestSession session = new TestSession(System.currentTimeMillis(), MatrixBenchmark.VERSION, mode);
            session.measurements.addAll(collectMeasurements());
            analyzer.summarize(session);
            if ("Diagnostic".equals(mode) && "Stable".equals(session.conditionStatus)) {
                analyzer.analyze(session, database.getNormalReferences(session.benchmarkVersion),
                        database.getSimilarReferences(session),
                        database.getRecentDiagnostics(session.benchmarkVersion,
                                PerformanceAnalyzer.PERSISTENT_RUNS - 1));
            }
            checkInterrupted();
            database.saveSession(session);
            return session;
        } finally {
            RUN_LOCK.unlock();
        }
    }

    /** Десять раз снимает показатели до и после замера и создаёт Measurement. При прерывании или критическом тепловом статусе останавливает серию. */
    private List<Measurement> collectMeasurements() {
        List<Measurement> measurements = new ArrayList<>(REPEAT_COUNT);
        for (int number = 1; number <= REPEAT_COUNT; number++) {
            checkInterrupted();
            DeviceState before = monitor.capture();
            checkThermal(before);
            long duration = benchmark.measure();
            checkInterrupted();
            DeviceState after = monitor.capture();
            checkThermal(after);
            if (duration <= 0) {
                throw new IllegalStateException("Не удалось измерить время вычислений.");
            }
            measurements.add(new Measurement(number, duration, before, after));
        }
        return measurements;
    }

    /** Прерывает серию при статусе Critical, Emergency или Shutdown, чтобы незавершённые измерения не записывались в историю. */
    private void checkThermal(DeviceState state) {
        if ("Critical".equals(state.thermalStatus) || "Emergency".equals(state.thermalStatus)
                || "Shutdown".equals(state.thermalStatus)) {
            throw new IllegalStateException("Тест остановлен из-за критического теплового статуса.");
        }
    }

    /** Проверяет запрос на прерывание фонового потока и отменяет серию до сохранения. */
    private void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Тест прерван.");
        }
    }
}
