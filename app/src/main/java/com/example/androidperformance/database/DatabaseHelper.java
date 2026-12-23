package com.example.androidperformance.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;

import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Создаёт SQLite-базу и обеспечивает атомарное сохранение серий, чтение истории и выборку эталонов. */
public final class DatabaseHelper extends SQLiteOpenHelper {
    /** Имя локального файла SQLite, в котором приложение хранит историю. */
    private static final String DB_NAME = "performance.db";
    /** Текущая версия схемы SQLite, используемая при создании базы и миграциях. */
    private static final int DB_VERSION = 1;
    /** Обязательное число измерений при сохранении завершённой серии. */
    private static final int MEASUREMENT_COUNT = 10;
    /** Имя таблицы, содержащей агрегированные результаты серий. */
    private static final String SESSION_TABLE = "test_sessions";
    /** Имя таблицы, содержащей отдельные измерения серий. */
    private static final String MEASUREMENT_TABLE = "measurements";
    /** Порядок истории от ранних серий к поздним с идентификатором как дополнительным ключом. */
    private static final String CHRONOLOGICAL_ORDER = "created_at ASC, id ASC";
    /** Общий SQL-фильтр по версии, стабильности и трём категориям условий. Знаки вопроса заменяются параметрами запроса. */
    private static final String CONDITION_SELECTION =
            "benchmark_version = ? AND condition_status = ? AND thermal_status = ? "
                    + "AND power_save = ? AND memory_group = ?";

    /** Создаёт помощник для основной базы приложения. Файл базы открывается SQLiteOpenHelper при первом обращении. */
    public DatabaseHelper(Context context) {
        this(context, DB_NAME);
    }

    /** Создаёт помощник с указанным именем файла. Этот конструктор используется инструментальными тестами для отдельной базы. */
    DatabaseHelper(Context context, String databaseName) {
        super(context.getApplicationContext(), databaseName, null, DB_VERSION);
    }

    /** Включает проверку внешних ключей при открытии соединения с SQLite. */
    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    /** При первом создании базы создаёт таблицы серий и измерений, ограничения целостности и индекс для поиска эталонов. */
    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("""
                CREATE TABLE test_sessions (
                    id INTEGER PRIMARY KEY,
                    created_at INTEGER NOT NULL,
                    benchmark_version INTEGER NOT NULL,
                    mode TEXT NOT NULL CHECK (mode IN ('Reference', 'Diagnostic')),
                    thermal_status TEXT NOT NULL,
                    power_save TEXT NOT NULL,
                    memory_group TEXT NOT NULL,
                    total_ram_bytes INTEGER,
                    median_ram_bytes INTEGER,
                    median_ms REAL NOT NULL CHECK (median_ms > 0),
                    condition_status TEXT NOT NULL CHECK (condition_status IN ('Stable', 'Changed', 'Unknown')),
                    normal_ref_ms REAL,
                    group_ref_ms REAL,
                    result TEXT NOT NULL
                )
                """);

        db.execSQL("""
                CREATE TABLE measurements (
                    id INTEGER PRIMARY KEY,
                    session_id INTEGER NOT NULL REFERENCES test_sessions(id) ON DELETE CASCADE,
                    run_number INTEGER NOT NULL CHECK (run_number BETWEEN 1 AND 10),
                    duration_ns INTEGER NOT NULL CHECK (duration_ns > 0),
                    thermal_before TEXT NOT NULL,
                    thermal_after TEXT NOT NULL,
                    power_save_before TEXT NOT NULL,
                    power_save_after TEXT NOT NULL,
                    available_ram_before INTEGER,
                    available_ram_after INTEGER,
                    ram_threshold_before INTEGER,
                    ram_threshold_after INTEGER,
                    low_memory_before TEXT NOT NULL,
                    low_memory_after TEXT NOT NULL,
                    UNIQUE (session_id, run_number)
                )
                """);

        db.execSQL("""
                CREATE INDEX idx_sessions_reference_conditions ON test_sessions (
                    benchmark_version, mode, condition_status, thermal_status, power_save, memory_group
                )
                """);
    }

    /** Обрабатывает переход версии схемы. Для версии 1 миграции ещё не определены, поэтому неизвестный переход вызывает исключение. */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // При изменении схемы здесь нужно добавить миграции между версиями.
        throw new SQLiteException("Missing database migration from " + oldVersion + " to " + newVersion);
    }

    /** Проверяет новую серию и десять уникальных номеров повторов, сохраняет все записи одной транзакцией и назначает идентификаторы после успешной фиксации. */
    public synchronized long saveSession(TestSession session) {
        Objects.requireNonNull(session);
        if (session.id != 0 || session.measurements.size() != MEASUREMENT_COUNT) {
            throw new IllegalArgumentException("Expected a new session with ten measurements");
        }
        if (!Double.isFinite(session.medianMs) || session.medianMs <= 0) {
            throw new IllegalArgumentException("Session median must be a positive finite value");
        }

        boolean[] seen = new boolean[MEASUREMENT_COUNT + 1];
        for (Measurement measurement : session.measurements) {
            int number = measurement.runNumber;
            if (number < 1 || number > MEASUREMENT_COUNT || seen[number]
                    || measurement.id != 0 || measurement.sessionId != 0) {
                throw new IllegalArgumentException("Each measurement must be new with a unique run number from 1 to 10");
            }
            seen[number] = true;
        }

        ContentValues values = new ContentValues();
        values.put("created_at", session.createdAt);
        values.put("benchmark_version", session.benchmarkVersion);
        values.put("mode", session.mode);
        values.put("thermal_status", session.thermalStatus);
        values.put("power_save", session.powerSave);
        values.put("memory_group", session.memoryGroup);
        values.put("total_ram_bytes", session.totalRamBytes);
        values.put("median_ram_bytes", session.medianRamBytes);
        values.put("median_ms", session.medianMs);
        values.put("condition_status", session.conditionStatus);
        values.put("normal_ref_ms", session.normalRefMs);
        values.put("group_ref_ms", session.groupRefMs);
        values.put("result", session.result);

        SQLiteDatabase db = getWritableDatabase();
        long sessionId;
        List<Long> measurementIds = new ArrayList<>(MEASUREMENT_COUNT);
        db.beginTransaction();
        try {
            sessionId = db.insertOrThrow(SESSION_TABLE, null, values);
            for (Measurement measurement : session.measurements) {
                measurementIds.add(insertMeasurement(db, sessionId, measurement));
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        // Назначаем идентификаторы объектам только после успешного завершения транзакции.
        session.id = sessionId;
        for (int i = 0; i < session.measurements.size(); i++) {
            Measurement measurement = session.measurements.get(i);
            measurement.id = measurementIds.get(i);
            measurement.sessionId = sessionId;
        }
        return sessionId;
    }

    /** Преобразует одно измерение и снимки до и после в строку SQLite. Возвращает идентификатор вставленной записи. */
    private long insertMeasurement(SQLiteDatabase db, long sessionId, Measurement measurement) {
        ContentValues values = new ContentValues();
        values.put("session_id", sessionId);
        values.put("run_number", measurement.runNumber);
        values.put("duration_ns", measurement.durationNs);
        values.put("thermal_before", measurement.before.thermalStatus);
        values.put("thermal_after", measurement.after.thermalStatus);
        values.put("power_save_before", measurement.before.powerSave);
        values.put("power_save_after", measurement.after.powerSave);
        values.put("available_ram_before", measurement.before.availableRamBytes);
        values.put("available_ram_after", measurement.after.availableRamBytes);
        values.put("ram_threshold_before", measurement.before.thresholdBytes);
        values.put("ram_threshold_after", measurement.after.thresholdBytes);
        values.put("low_memory_before", measurement.before.lowMemory);
        values.put("low_memory_after", measurement.after.lowMemory);
        return db.insertOrThrow(MEASUREMENT_TABLE, null, values);
    }

    /** Возвращает агрегированные серии указанной версии в хронологическом порядке без загрузки отдельных измерений. */
    public List<TestSession> getHistory(int version) {
        return readSessions("benchmark_version = ?", new String[]{String.valueOf(version)},
                CHRONOLOGICAL_ORDER, null);
    }

    /** Возвращает стабильные серии той же версии с совпадающими тепловым статусом, энергосбережением и категорией памяти. */
    public List<TestSession> getHistoryForConditions(TestSession session) {
        if (!"Stable".equals(session.conditionStatus)) {
            return new ArrayList<>();
        }
        return readSessions(CONDITION_SELECTION, conditionArgs(session), CHRONOLOGICAL_ORDER, null);
    }

    /** Загружает по идентификатору одну серию вместе с её измерениями. Если запись не найдена, возвращает null. */
    public TestSession getSessionById(long id) {
        try (Cursor cursor = getReadableDatabase().query(SESSION_TABLE, null, "id = ?",
                new String[]{String.valueOf(id)}, null, null, null)) {
            if (!cursor.moveToFirst()) {
                return null;
            }
            TestSession session = readSession(cursor);
            session.measurements.addAll(readMeasurements(session));
            return session;
        }
    }

    /** Возвращает медианные времена стабильных эталонов Normal, Off, High для указанной версии теста. */
    public List<Double> getNormalReferences(int version) {
        return getReferenceTimes(new String[]{String.valueOf(version), "Stable", "Normal", "Off", "High"});
    }

    /** Возвращает медианные времена стабильных эталонов с теми же условиями и версией, что у переданной серии. */
    public List<Double> getSimilarReferences(TestSession session) {
        if (!"Stable".equals(session.conditionStatus)) {
            return new ArrayList<>();
        }
        return getReferenceTimes(conditionArgs(session));
    }

    /** Возвращает указанное число последних диагностических серий, включая серии с изменившимися условиями, от новых к старым. */
    public List<TestSession> getRecentDiagnostics(int version, int limit) {
        if (limit <= 0) {
            return new ArrayList<>();
        }
        return readSessions("benchmark_version = ? AND mode = ?",
                new String[]{String.valueOf(version), "Diagnostic"},
                "created_at DESC, id DESC", String.valueOf(limit));
    }

    /** Формирует параметры поиска по версии, стабильности и трём категориям условий без вставки значений непосредственно в SQL. */
    private String[] conditionArgs(TestSession session) {
        return new String[]{String.valueOf(session.benchmarkVersion), "Stable", session.thermalStatus,
                session.powerSave, session.memoryGroup};
    }

    /** Выбирает из базы медианные времена эталонных серий по заданным параметрам условий. */
    private List<Double> getReferenceTimes(String[] conditions) {
        List<Double> times = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(SESSION_TABLE, new String[]{"median_ms"},
                CONDITION_SELECTION + " AND mode = 'Reference'", conditions,
                null, null, CHRONOLOGICAL_ORDER)) {
            while (cursor.moveToNext()) {
                times.add(cursor.getDouble(0));
            }
        }
        return times;
    }

    /** Выполняет параметризованный запрос к таблице серий и преобразует найденные строки в объекты TestSession. */
    private List<TestSession> readSessions(String selection, String[] selectionArgs,
                                           String order, String limit) {
        List<TestSession> sessions = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(SESSION_TABLE, null, selection,
                selectionArgs, null, null, order, limit)) {
            while (cursor.moveToNext()) {
                sessions.add(readSession(cursor));
            }
        }
        return sessions;
    }

    /** Читает поля текущей строки курсора SQLite и создаёт объект серии без подробных измерений. */
    private TestSession readSession(Cursor cursor) {
        TestSession session = new TestSession(cursor.getLong(cursor.getColumnIndexOrThrow("created_at")),
                cursor.getInt(cursor.getColumnIndexOrThrow("benchmark_version")),
                getString(cursor, "mode"));
        session.id = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
        session.thermalStatus = getString(cursor, "thermal_status");
        session.powerSave = getString(cursor, "power_save");
        session.memoryGroup = getString(cursor, "memory_group");
        session.totalRamBytes = getNullableLong(cursor, "total_ram_bytes");
        session.medianRamBytes = getNullableLong(cursor, "median_ram_bytes");
        session.medianMs = cursor.getDouble(cursor.getColumnIndexOrThrow("median_ms"));
        session.conditionStatus = getString(cursor, "condition_status");
        session.normalRefMs = getNullableDouble(cursor, "normal_ref_ms");
        session.groupRefMs = getNullableDouble(cursor, "group_ref_ms");
        session.result = getString(cursor, "result");
        return session;
    }

    /** Загружает измерения серии по порядку, восстанавливает снимки и повторно вычисляет категорию памяти из сохранённых данных. */
    private List<Measurement> readMeasurements(TestSession session) {
        List<Measurement> measurements = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(MEASUREMENT_TABLE, null, "session_id = ?",
                new String[]{String.valueOf(session.id)}, null, null, "run_number ASC")) {
            while (cursor.moveToNext()) {
                DeviceState before = new DeviceState(getString(cursor, "thermal_before"),
                        getString(cursor, "power_save_before"), getString(cursor, "low_memory_before"),
                        getNullableLong(cursor, "available_ram_before"), session.totalRamBytes,
                        getNullableLong(cursor, "ram_threshold_before"));
                DeviceState after = new DeviceState(getString(cursor, "thermal_after"),
                        getString(cursor, "power_save_after"), getString(cursor, "low_memory_after"),
                        getNullableLong(cursor, "available_ram_after"), session.totalRamBytes,
                        getNullableLong(cursor, "ram_threshold_after"));
                Measurement measurement = new Measurement(
                        cursor.getInt(cursor.getColumnIndexOrThrow("run_number")),
                        cursor.getLong(cursor.getColumnIndexOrThrow("duration_ns")), before, after);
                measurement.id = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
                measurement.sessionId = session.id;
                measurements.add(measurement);
            }
        }
        return measurements;
    }

    /** Считывает строку указанного столбца текущей записи курсора. */
    private String getString(Cursor cursor, String name) {
        return cursor.getString(cursor.getColumnIndexOrThrow(name));
    }

    /** Считывает целое значение из столбца или возвращает null, если в SQLite хранится NULL. */
    private Long getNullableLong(Cursor cursor, String name) {
        int column = cursor.getColumnIndexOrThrow(name);
        return cursor.isNull(column) ? null : cursor.getLong(column);
    }

    /** Считывает дробное значение из столбца или возвращает null, если в SQLite хранится NULL. */
    private Double getNullableDouble(Cursor cursor, String name) {
        int column = cursor.getColumnIndexOrThrow(name);
        return cursor.isNull(column) ? null : cursor.getDouble(column);
    }
}
