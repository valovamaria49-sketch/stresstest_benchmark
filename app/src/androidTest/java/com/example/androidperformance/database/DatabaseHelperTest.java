package com.example.androidperformance.database;

import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.androidperformance.model.DeviceState;
import com.example.androidperformance.model.Measurement;
import com.example.androidperformance.model.TestSession;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** Проверяет работу SQLite, целостность связанных записей и выборку подходящих серий на Android. */
@RunWith(AndroidJUnit4.class)
public class DatabaseHelperTest {
    /** Имя отдельной базы, создаваемой для инструментальных тестов и удаляемой после каждого теста. */
    private static final String TEST_DB = "performance-test.db";
    /** Тестовый общий объём оперативной памяти в байтах. */
    private static final long TOTAL_RAM = 4_000_000_000L;
    /** Тестовый порог нехватки оперативной памяти в байтах. */
    private static final long THRESHOLD = 500_000_000L;
    private Context context;
    private DatabaseHelper database;

    /** Перед каждым тестом создаёт отдельную тестовую базу и подготавливает необходимые объекты. */
    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(TEST_DB);
        database = new DatabaseHelper(context, TEST_DB);
    }

    /** После каждого теста закрывает и удаляет отдельную тестовую базу. */
    @After
    public void tearDown() {
        database.close();
        context.deleteDatabase(TEST_DB);
    }

    /** Проверяет сохранение десяти измерений и восстановление всех полей серии после повторного открытия базы. */
    @Test
    public void savesTenMeasurementsAndRestoresEveryFieldAfterReopening() {
        TestSession session = session(1234, 1, "Diagnostic", "Severe", "On", "Medium", "Stable", 135.5);
        session.normalRefMs = 100.0;
        session.groupRefMs = 130.0;
        session.result = "Expected slowdown";
        long id = database.saveSession(session);

        assertTrue(id > 0);
        assertEquals(id, session.id);
        assertCounts(1, 10);
        for (Measurement measurement : session.measurements) {
            assertTrue(measurement.id > 0);
            assertEquals(id, measurement.sessionId);
        }
        database.close();
        database = new DatabaseHelper(context, TEST_DB);

        TestSession loaded = database.getSessionById(id);
        assertNotNull(loaded);
        assertEquals(session.createdAt, loaded.createdAt);
        assertEquals(session.benchmarkVersion, loaded.benchmarkVersion);
        assertEquals(session.mode, loaded.mode);
        assertEquals(session.thermalStatus, loaded.thermalStatus);
        assertEquals(session.powerSave, loaded.powerSave);
        assertEquals(session.memoryGroup, loaded.memoryGroup);
        assertEquals(session.totalRamBytes, loaded.totalRamBytes);
        assertEquals(session.medianRamBytes, loaded.medianRamBytes);
        assertEquals(session.medianMs, loaded.medianMs, 0.0001);
        assertEquals(session.conditionStatus, loaded.conditionStatus);
        assertEquals(session.normalRefMs, loaded.normalRefMs);
        assertEquals(session.groupRefMs, loaded.groupRefMs);
        assertEquals(session.result, loaded.result);
        assertEquals(10, loaded.measurements.size());
        for (int i = 0; i < 10; i++) {
            Measurement expected = session.measurements.get(i);
            Measurement actual = loaded.measurements.get(i);
            assertEquals(i + 1, actual.runNumber);
            assertEquals(expected.id, actual.id);
            assertEquals(id, actual.sessionId);
            assertEquals(expected.durationNs, actual.durationNs);
            assertStateEquals(expected.before, actual.before);
            assertStateEquals(expected.after, actual.after);
        }
        assertEquals(1, database.getHistory(1).size());
        assertTrue(database.getHistory(1).get(0).measurements.isEmpty());
        assertNull(database.getSessionById(-1));
    }

    /** Проверяет сохранение отсутствующих показателей и эталонов как NULL и восстановление категории Unknown. */
    @Test
    public void preservesNullsForUnknownConditionsAndMissingReferences() {
        TestSession unknown = new TestSession(1, 1, "Diagnostic");
        unknown.thermalStatus = "Unknown";
        unknown.powerSave = "Unknown";
        unknown.memoryGroup = "Unknown";
        unknown.conditionStatus = "Unknown";
        unknown.result = "Unknown conditions";
        unknown.medianMs = 100;
        DeviceState state = new DeviceState("Unknown", "Unknown", "Unknown", null, null, null);
        for (int i = 1; i <= 10; i++) {
            unknown.measurements.add(new Measurement(i, 100_000_000L, state, state));
        }

        TestSession loaded = database.getSessionById(database.saveSession(unknown));
        assertNull(loaded.totalRamBytes);
        assertNull(loaded.medianRamBytes);
        assertNull(loaded.normalRefMs);
        assertNull(loaded.groupRefMs);
        assertEquals("Unknown", loaded.measurements.get(0).before.memoryGroup);
        assertNull(loaded.measurements.get(0).before.availableRamBytes);
        assertNull(loaded.measurements.get(0).after.thresholdBytes);
        assertTrue(database.getSimilarReferences(loaded).isEmpty());
        assertTrue(database.getHistoryForConditions(loaded).isEmpty());
    }

    /** Проверяет фильтрацию эталонов и истории по режиму, версии, стабильности и всем трём условиям. */
    @Test
    public void filtersReferenceAndComparableHistoryByModeVersionAndAllThreeConditions() {
        database.saveSession(session(1, 1, "Reference", "Normal", "Off", "High", "Stable", 100));
        database.saveSession(session(2, 1, "Reference", "Normal", "Off", "High", "Stable", 102));
        database.saveSession(session(3, 1, "Diagnostic", "Normal", "Off", "High", "Stable", 500));
        database.saveSession(session(4, 2, "Reference", "Normal", "Off", "High", "Stable", 400));
        database.saveSession(session(5, 1, "Reference", "Severe", "On", "Medium", "Stable", 140));
        database.saveSession(session(6, 1, "Reference", "Severe", "On", "Medium", "Stable", 141));
        database.saveSession(session(7, 1, "Diagnostic", "Severe", "On", "Medium", "Stable", 142));
        database.saveSession(session(8, 1, "Reference", "Moderate", "On", "Medium", "Stable", 160));
        database.saveSession(session(9, 1, "Reference", "Severe", "Off", "Medium", "Stable", 161));
        database.saveSession(session(10, 1, "Reference", "Severe", "On", "High", "Stable", 162));
        database.saveSession(session(11, 1, "Reference", "Severe", "On", "Medium", "Changed", 163));
        database.saveSession(session(12, 2, "Reference", "Severe", "On", "Medium", "Stable", 164));
        database.saveSession(session(13, 1, "Reference", "Normal", "Off", "High", "Changed", 200));

        TestSession current = session(14, 1, "Diagnostic", "Severe", "On", "Medium", "Stable", 143);
        assertEquals(Arrays.asList(100.0, 102.0), database.getNormalReferences(1));
        assertEquals(Arrays.asList(140.0, 141.0), database.getSimilarReferences(current));
        List<TestSession> comparable = database.getHistoryForConditions(current);
        assertEquals(3, comparable.size());
        assertEquals(140.0, comparable.get(0).medianMs, 0);
        assertEquals(142.0, comparable.get(2).medianMs, 0);
        assertEquals(11, database.getHistory(1).size());
        assertEquals(2, database.getHistory(2).size());
    }

    /** Проверяет порядок последних диагностик и включение серий с изменившимися условиями. */
    @Test
    public void recentDiagnosticsIncludeChangedConditionsAndUseDeterministicOrdering() {
        TestSession first = session(1, 1, "Diagnostic", "Normal", "Off", "High", "Stable", 100);
        TestSession changed = session(3, 1, "Diagnostic", "Normal", "Off", "High", "Changed", 110);
        TestSession last = session(3, 1, "Diagnostic", "Severe", "On", "Medium", "Stable", 120);
        database.saveSession(first);
        database.saveSession(changed);
        database.saveSession(last);
        database.saveSession(session(4, 1, "Reference", "Normal", "Off", "High", "Stable", 100));
        database.saveSession(session(5, 2, "Diagnostic", "Normal", "Off", "High", "Stable", 100));

        List<TestSession> recent = database.getRecentDiagnostics(1, 2);
        assertEquals(2, recent.size());
        assertEquals(last.id, recent.get(0).id);
        assertEquals(changed.id, recent.get(1).id);
        assertEquals("Changed", recent.get(1).conditionStatus);
        assertTrue(database.getRecentDiagnostics(1, 0).isEmpty());
    }

    /** Проверяет откат всей транзакции при ошибке десятого измерения и возможность повторной записи после исправления. */
    @Test
    public void transactionRollsBackWhenTenthMeasurementFailsAndCanBeRetried() {
        TestSession invalid = session(1, 1, "Reference", "Normal", "Off", "High", "Stable", 100);
        Measurement last = invalid.measurements.get(9);
        invalid.measurements.set(9, new Measurement(10, 0, last.before, last.after));

        assertThrows(SQLiteConstraintException.class, () -> database.saveSession(invalid));
        assertCounts(0, 0);
        assertEquals(0, invalid.id);
        for (Measurement measurement : invalid.measurements) {
            assertEquals(0, measurement.id);
            assertEquals(0, measurement.sessionId);
        }

        invalid.measurements.set(9, last);
        assertTrue(database.saveSession(invalid) > 0);
        assertCounts(1, 10);
        assertThrows(IllegalArgumentException.class, () -> database.saveSession(invalid));
        assertCounts(1, 10);
    }

    /** Проверяет отказ в сохранении неполной серии и повторяющихся номеров измерений. */
    @Test
    public void rejectsIncompleteSeriesAndDuplicateRunNumbers() {
        TestSession incomplete = session(1, 1, "Reference", "Normal", "Off", "High", "Stable", 100);
        incomplete.measurements.remove(9);
        assertThrows(IllegalArgumentException.class, () -> database.saveSession(incomplete));
        TestSession duplicate = session(2, 1, "Reference", "Normal", "Off", "High", "Stable", 100);
        Measurement last = duplicate.measurements.get(9);
        duplicate.measurements.set(9, new Measurement(1, last.durationNs, last.before, last.after));
        assertThrows(IllegalArgumentException.class, () -> database.saveSession(duplicate));
        assertCounts(0, 0);
    }

    /** Проверяет внешний ключ и каскадное удаление измерений при удалении серии. */
    @Test
    public void enforcesForeignKeyAndDeletesRelatedRows() {
        long id = database.saveSession(session(1, 1, "Reference", "Normal", "Off", "High", "Stable", 100));
        SQLiteDatabase sql = database.getWritableDatabase();
        assertTrue(sql.isOpen());
        assertEquals(1, DatabaseUtils.longForQuery(sql, "PRAGMA foreign_keys", null));
        assertThrows(SQLiteConstraintException.class, () -> sql.execSQL(
                "UPDATE measurements SET session_id = ? WHERE session_id = ?",
                new Object[]{Long.MAX_VALUE, id}));
        assertCounts(1, 10);
        assertEquals(1, sql.delete("test_sessions", "id = ?", new String[]{String.valueOf(id)}));
        assertCounts(0, 0);
    }

    /** Создаёт тестовую серию с десятью измерениями и заданными условиями для проверки базы. */
    private TestSession session(long createdAt, int version, String mode, String thermal,
                                String power, String memoryGroup, String conditionStatus, double median) {
        TestSession session = new TestSession(createdAt, version, mode);
        long available = "High".equals(memoryGroup) ? 2_000_000_000L : 800_000_000L;
        String low = "Low".equals(memoryGroup) ? "Yes" : "No";
        DeviceState before = new DeviceState(thermal, power, low, available, TOTAL_RAM, THRESHOLD);
        DeviceState after = new DeviceState(thermal, power, low, available - 1_000_000L, TOTAL_RAM, THRESHOLD);
        session.thermalStatus = thermal;
        session.powerSave = power;
        session.memoryGroup = memoryGroup;
        session.totalRamBytes = TOTAL_RAM;
        session.medianRamBytes = available - 500_000L;
        session.medianMs = median;
        session.conditionStatus = conditionStatus;
        session.result = "Reference".equals(mode) ? "Reference saved" : "Normal";
        for (int i = 1; i <= 10; i++) {
            session.measurements.add(new Measurement(i, (long) (median * 1_000_000) + i, before, after));
        }
        return session;
    }

    /** Проверяет количество серий и измерений в тестовой базе. */
    private void assertCounts(long sessions, long measurements) {
        SQLiteDatabase db = database.getReadableDatabase();
        assertEquals(sessions, DatabaseUtils.queryNumEntries(db, "test_sessions"));
        assertEquals(measurements, DatabaseUtils.queryNumEntries(db, "measurements"));
    }

    /** Сравнивает все сохранённые поля двух снимков устройства. */
    private void assertStateEquals(DeviceState expected, DeviceState actual) {
        assertEquals(expected.thermalStatus, actual.thermalStatus);
        assertEquals(expected.powerSave, actual.powerSave);
        assertEquals(expected.memoryGroup, actual.memoryGroup);
        assertEquals(expected.lowMemory, actual.lowMemory);
        assertEquals(expected.availableRamBytes, actual.availableRamBytes);
        assertEquals(expected.totalRamBytes, actual.totalRamBytes);
        assertEquals(expected.thresholdBytes, actual.thresholdBytes);
    }
}
