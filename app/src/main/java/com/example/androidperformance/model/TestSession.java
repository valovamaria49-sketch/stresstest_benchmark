package com.example.androidperformance.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Хранит общие сведения о серии из десяти измерений, её условиях, медиане и результате сравнения с эталонами. */
public final class TestSession {
    /** Идентификатор серии в SQLite, присваивается после сохранения. */
    public long id;
    /** Время создания серии в миллисекундах Unix. */
    public final long createdAt;
    /** Версия вычислительной нагрузки для корректного сравнения результатов. */
    public final int benchmarkVersion;
    /** Режим серии: Reference для эталона или Diagnostic для диагностики. */
    public final String mode;

    /** Обобщённый тепловой статус по всем снимкам серии. */
    public String thermalStatus;
    /** Обобщённое состояние энергосбережения за серию. */
    public String powerSave;
    /** Обобщённая категория доступной RAM за серию. */
    public String memoryGroup;
    /** Общий объём RAM устройства в байтах, если он известен. */
    public Long totalRamBytes;
    /** Медиана известных значений доступной RAM из снимков серии в байтах. */
    public Long medianRamBytes;
    /** Медианное время десяти измерений в миллисекундах. */
    public double medianMs;
    /** Стабильность условий: Stable, Changed или Unknown. */
    public String conditionStatus;
    /** Медиана общего эталона в миллисекундах или null при недостатке данных. */
    public Double normalRefMs;
    /** Медиана эталона аналогичных условий в миллисекундах или null при недостатке данных. */
    public Double groupRefMs;
    /** Итог анализа либо статус сохранения эталонной серии. */
    public String result;

    /** Измерения серии; при загрузке только сводной истории список может быть пустым. */
    public final List<Measurement> measurements = new ArrayList<>();

    /** Создаёт серию с датой в миллисекундах Unix, версией вычислительного теста и выбранным режимом. */
    public TestSession(long createdAt, int version, String mode) {
        this.createdAt = createdAt;
        this.benchmarkVersion = version;
        this.mode = Objects.requireNonNull(mode);
    }
}
