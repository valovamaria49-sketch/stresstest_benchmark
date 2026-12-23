package com.example.androidperformance.ui;

import android.os.Bundle;
import android.util.Log;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.androidperformance.R;
import com.example.androidperformance.benchmark.MatrixBenchmark;
import com.example.androidperformance.database.DatabaseHelper;
import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Экран истории серий. Показывает список и подробности каждого измерения выбранной серии. */
public class HistoryActivity extends AppCompatActivity {
    private DatabaseHelper database;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private List<TestSession> sessions = new ArrayList<>();

    /** Инициализирует экран, обработчики нажатий и фоновую загрузку данных при создании Activity. */
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_history);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.history_container), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int padding = getResources().getDimensionPixelSize(R.dimen.screen_padding);
            view.setPadding(padding + bars.left, padding + bars.top,
                    padding + bars.right, padding + bars.bottom);
            return insets;
        });
        database = new DatabaseHelper(getApplicationContext());
        findViewById(R.id.back_button).setOnClickListener(view -> finish());
        ListView list = findViewById(R.id.history_list);
        list.setOnItemClickListener((parent, view, position, id) ->
                showSessionDetails(sessions.get(position).id));
        loadHistory();
    }

    /** Загружает агрегированные серии из SQLite в фоновом потоке и заполняет список на экране. */
    private void loadHistory() {
        executor.execute(() -> {
            try {
                List<TestSession> history = database.getHistory(MatrixBenchmark.VERSION);
                List<String> rows = new ArrayList<>();
                for (TestSession session : history) {
                    rows.add(MainActivity.formatDate(session.createdAt) + " · "
                            + MainActivity.formatTime(session.medianMs)
                            + "\n" + MainActivity.label(session.mode) + " · " + MainActivity.label(session.result)
                            + "\n" + MainActivity.formatCategory(session)
                            + "\n" + MainActivity.label(session.thermalStatus) + " · "
                            + MainActivity.label(session.powerSave) + " · "
                            + MainActivity.label(session.memoryGroup));
                }
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    sessions = history;
                    ListView list = findViewById(R.id.history_list);
                    list.setAdapter(new ArrayAdapter<>(this, R.layout.item_session, rows));
                    ((TextView) findViewById(R.id.history_status)).setText(history.isEmpty()
                            ? getString(R.string.history_empty)
                            : getString(R.string.history_count, history.size()));
                });
            } catch (RuntimeException error) {
                Log.e("AndroidPerformance", "Cannot read history", error);
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) {
                        ((TextView) findViewById(R.id.history_status)).setText(R.string.database_error);
                    }
                });
            }
        });
    }

    /** По идентификатору загружает серию с измерениями и показывает диалог с эталонами и состоянием до и после каждого повтора. */
    private void showSessionDetails(long id) {
        executor.execute(() -> {
            try {
                TestSession session = database.getSessionById(id);
                if (session == null) throw new IllegalStateException("Session not found");
                StringBuilder details = new StringBuilder();
                details.append(MainActivity.formatDate(session.createdAt)).append("\n")
                        .append(MainActivity.label(session.mode)).append(" · ")
                        .append(MainActivity.label(session.result)).append("\n")
                        .append("Медиана: ").append(MainActivity.formatTime(session.medianMs)).append("\n\n")
                        .append(MainActivity.formatCategory(session)).append("\n")
                        .append(MainActivity.formatConditions(session)).append("\n\n")
                        .append(MainActivity.formatReferences(session)).append("\n\n");
                for (Measurement measurement : session.measurements) {
                    details.append("Измерение ").append(measurement.runNumber).append(" — ")
                            .append(MainActivity.formatTime(measurement.durationNs / 1_000_000.0))
                            .append("\nДо: ").append(formatSnapshot(measurement.before))
                            .append("\nПосле: ").append(formatSnapshot(measurement.after))
                            .append("\n\n");
                }
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    new AlertDialog.Builder(this)
                            .setTitle(getString(R.string.session_details, id))
                            .setMessage(details)
                            .setPositiveButton(R.string.close, null)
                            .show();
                });
            } catch (RuntimeException error) {
                Log.e("AndroidPerformance", "Cannot load series", error);
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) {
                        new AlertDialog.Builder(this).setMessage(R.string.database_error)
                                .setPositiveButton(R.string.close, null).show();
                    }
                });
            }
        });
    }

    /** Формирует для истории описание одного системного снимка, включая RAM, порог и признак нехватки памяти. */
    private String formatSnapshot(DeviceState state) {
        return MainActivity.label(state.thermalStatus) + ", энергосбережение "
                + MainActivity.label(state.powerSave) + ", " + MainActivity.label(state.memoryGroup)
                + "\nRAM: " + MainActivity.formatRam(state.availableRamBytes, state.totalRamBytes)
                + ", порог " + MainActivity.formatRam(state.thresholdBytes, null)
                + ", нехватка памяти по Android: " + MainActivity.label(state.lowMemory);
    }

    /** При уничтожении экрана завершает работу фонового исполнителя и закрывает базу после ожидающих операций. */
    @Override
    protected void onDestroy() {
        executor.execute(database::close);
        executor.shutdown();
        super.onDestroy();
    }
}
