package com.example.androidperformance.ui;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.androidperformance.R;
import com.example.androidperformance.analysis.PerformanceAnalyzer;
import com.example.androidperformance.benchmark.DeviceMonitor;
import com.example.androidperformance.benchmark.MatrixBenchmark;
import com.example.androidperformance.benchmark.TestRunner;
import com.example.androidperformance.database.DatabaseHelper;
import com.example.androidperformance.model.TestSession;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Главный экран приложения. Запускает серию в фоновом потоке и показывает результат, условия и график. */
public class MainActivity extends AppCompatActivity {
    private DatabaseHelper database;
    private TestRunner runner;
    private HistoryChartView chart;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TestSession currentSession;
    private String mode = "Diagnostic";
    private boolean similarOnly;
    private Future<?> activeTest;
    private int chartRequest;

    /** Инициализирует экран, обработчики нажатий и фоновую загрузку данных при создании Activity. */
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_container), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        database = new DatabaseHelper(getApplicationContext());
        chart = findViewById(R.id.history_chart);
        RadioGroup modeSelector = findViewById(R.id.mode_selector);
        modeSelector.setOnCheckedChangeListener((group, id) ->
                mode = id == R.id.mode_reference ? "Reference" : "Diagnostic");
        RadioGroup filter = findViewById(R.id.chart_filter);
        filter.setOnCheckedChangeListener((group, id) -> {
            similarOnly = id == R.id.filter_similar;
            refreshChart();
        });
        findViewById(R.id.start_test).setOnClickListener(view -> startTest());
        findViewById(R.id.open_history).setOnClickListener(view -> openHistory());
        setBusy(true, getString(R.string.loading_history));

        executor.execute(() -> {
            try {
                runner = new TestRunner(new MatrixBenchmark(), new DeviceMonitor(getApplicationContext()),
                        new PerformanceAnalyzer(), database);
                List<TestSession> history = database.getHistory(MatrixBenchmark.VERSION);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (!history.isEmpty()) {
                        showResult(history.get(history.size() - 1));
                    }
                    setBusy(false, "");
                    refreshChart();
                });
            } catch (RuntimeException error) {
                Log.e("AndroidPerformance", "Cannot initialize", error);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    ((ProgressBar) findViewById(R.id.test_progress)).setVisibility(View.GONE);
                    ((TextView) findViewById(R.id.test_status)).setText(R.string.database_error);
                });
            }
        });
    }

    /** Блокирует повторный запуск и передаёт выполнение выбранной серии в фоновый поток. После завершения обновляет экран или показывает ошибку. */
    private void startTest() {
        setBusy(true, getString(R.string.test_running));
        String selectedMode = mode;
        activeTest = executor.submit(() -> {
            try {
                TestSession session = runner.run(selectedMode);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    showResult(session);
                    setBusy(false, getString(R.string.test_saved));
                    refreshChart();
                });
            } catch (RuntimeException error) {
                Log.e("AndroidPerformance", "Series failed", error);
                String message = error instanceof IllegalStateException
                        ? error.getMessage() : getString(R.string.test_error);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    setBusy(false, message);
                });
            }
        });
    }

    /** Меняет доступность кнопок и видимость индикатора, а также показывает сообщение о текущем состоянии выполнения. */
    private void setBusy(boolean busy, String message) {
        findViewById(R.id.start_test).setEnabled(!busy);
        findViewById(R.id.mode_diagnostic).setEnabled(!busy);
        findViewById(R.id.mode_reference).setEnabled(!busy);
        findViewById(R.id.open_history).setEnabled(!busy);
        findViewById(R.id.test_progress).setVisibility(busy ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.test_status)).setText(message);
    }

    /** Отображает на главном экране медиану, результат анализа, системные условия и эталоны выбранной серии. */
    private void showResult(TestSession session) {
        currentSession = session;
        findViewById(R.id.result_content).setVisibility(View.VISIBLE);
        findViewById(R.id.empty_result).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.result_date)).setText(getString(R.string.result_date,
                formatDate(session.createdAt), label(session.mode)));
        ((TextView) findViewById(R.id.result_time)).setText(formatTime(session.medianMs));
        ((TextView) findViewById(R.id.result_verdict)).setText(label(session.result));
        ((TextView) findViewById(R.id.result_category)).setText(formatCategory(session));
        ((TextView) findViewById(R.id.result_conditions)).setText(formatConditions(session));
        ((TextView) findViewById(R.id.result_references)).setText(formatReferences(session));
    }

    /** Загружает историю текущей версии в фоне, при необходимости фильтрует по условиям и передаёт результаты графику. */
    private void refreshChart() {
        int request = ++chartRequest;
        TestSession session = currentSession;
        boolean filter = similarOnly;
        TextView message = findViewById(R.id.chart_message);
        if (filter && (session == null || !"Stable".equals(session.conditionStatus))) {
            chart.setSessions(new ArrayList<>(), 0);
            message.setText(R.string.filter_unavailable);
            return;
        }
        executor.execute(() -> {
            try {
                List<TestSession> history = filter
                        ? database.getHistoryForConditions(session)
                        : database.getHistory(MatrixBenchmark.VERSION);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing() || request != chartRequest) return;
                    chart.setSessions(history, session == null ? 0 : session.id);
                    message.setText(getString(R.string.chart_count, history.size()));
                });
            } catch (RuntimeException error) {
                Log.e("AndroidPerformance", "Cannot load chart", error);
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing() && request == chartRequest) {
                        message.setText(R.string.database_error);
                    }
                });
            }
        });
    }

    /** Открывает экран истории тестовых серий. */
    private void openHistory() {
        startActivity(new Intent(this, HistoryActivity.class));
    }

    /** Формирует читаемую категорию условий из теплового статуса, режима питания и группы RAM. */
    static String formatCategory(TestSession session) {
        if ("Unknown".equals(session.conditionStatus)) {
            return "Неизвестные условия";
        }
        if ("Changed".equals(session.conditionStatus)) {
            return "Условия изменились";
        }
        List<String> factors = new ArrayList<>();
        if (!"Normal".equals(session.thermalStatus)) factors.add(label(session.thermalStatus));
        if ("On".equals(session.powerSave)) factors.add("Энергосбережение");
        if (!"High".equals(session.memoryGroup)) factors.add(label(session.memoryGroup));
        return factors.isEmpty() ? "Нормальные условия" : String.join(" + ", factors);
    }

    /** Формирует текст с категориями устройства, доступной и общей памятью и стабильностью условий. */
    static String formatConditions(TestSession session) {
        return "Тепловой статус: " + label(session.thermalStatus)
                + "\nЭнергосбережение: " + label(session.powerSave)
                + "\nЗапас RAM: " + label(session.memoryGroup)
                + "\nДоступная RAM (медиана): " + formatRam(session.medianRamBytes, session.totalRamBytes)
                + "\nОбщий объём RAM: " + formatRam(session.totalRamBytes, null)
                + "\nСтабильность: " + label(session.conditionStatus);
    }

    /** Формирует строки общего эталона и эталона аналогичных условий с отклонениями текущей медианы. */
    static String formatReferences(TestSession session) {
        return "Общий эталон: " + formatReference(session.normalRefMs, session.medianMs)
                + "\nАналогичные условия: " + formatReference(session.groupRefMs, session.medianMs);
    }

    /** Показывает эталон в миллисекундах и процент отклонения текущего результата. При отсутствии эталона сообщает о недостатке данных. */
    private static String formatReference(Double baseline, double current) {
        if (baseline == null) return "Недостаточно данных";
        return formatTime(baseline) + " (" + String.format(Locale.getDefault(), "%+.1f%%",
                100.0 * (current / baseline - 1.0)) + ")";
    }

    /** Форматирует время в миллисекундах с двумя знаками после запятой согласно настройкам языка устройства. */
    static String formatTime(double ms) {
        return String.format(Locale.getDefault(), "%.2f мс", ms);
    }

    /** Переводит байты в MiB и при известном общем объёме добавляет процент доступной памяти. */
    static String formatRam(Long bytes, Long total) {
        if (bytes == null) return "Нет данных";
        String value = String.format(Locale.getDefault(), "%.1f MiB", bytes / 1_048_576.0);
        if (total != null && total > 0) {
            value += String.format(Locale.getDefault(), " (%.1f%%)", 100.0 * bytes / total);
        }
        return value;
    }

    /** Преобразует дату серии из миллисекунд Unix в строку согласно настройкам устройства. */
    static String formatDate(long time) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(new Date(time));
    }

    /** Преобразует сохранённые английские категории и результаты в понятные русские подписи для интерфейса. */
    static String label(String value) {
        if (value == null) return "Неизвестно";
        switch (value) {
            case "Normal": return "Норма";
            case "Light": return "Небольшой нагрев";
            case "Moderate": return "Умеренный нагрев";
            case "Severe": return "Сильный нагрев";
            case "Critical": return "Критический статус";
            case "Emergency": return "Аварийный статус";
            case "Shutdown": return "Предельный статус";
            case "Off": return "Выключено";
            case "On": return "Включено";
            case "High": return "Достаточный запас RAM";
            case "Medium": return "Сниженный запас RAM";
            case "Low": return "Нехватка RAM";
            case "Yes": return "Да";
            case "No": return "Нет";
            case "Mixed": return "Менялось";
            case "Stable": return "Стабильные условия";
            case "Changed": return "Условия изменились";
            case "Unknown": return "Неизвестно";
            case "Diagnostic": return "Диагностика";
            case "Reference": return "Сбор эталона";
            case "Reference saved": return "Эталон сохранён";
            case "Expected slowdown": return "Ожидаемое замедление";
            case "Unusual slowdown": return "Необычное замедление";
            case "Persistent slowdown": return "Устойчивое замедление";
            case "Insufficient data": return "Недостаточно данных";
            case "Changed conditions": return "Условия изменились";
            case "Unknown conditions": return "Неизвестные условия";
            default: return value;
        }
    }

    /** При уничтожении экрана отменяет выполняемый тест, затем закрывает базу и завершает фоновый исполнитель. */
    @Override
    protected void onDestroy() {
        if (activeTest != null) activeTest.cancel(true);
        executor.execute(database::close);
        executor.shutdown();
        super.onDestroy();
    }
}
