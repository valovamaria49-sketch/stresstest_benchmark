package com.example.androidperformance.model;

import java.util.Objects;

/** Описывает одно умножение матриц. Содержит время в наносекундах и снимки устройства до и после вычисления. */
public final class Measurement {
    /** Идентификатор записи измерения, присваивается после сохранения в SQLite. */
    public long id;
    /** Идентификатор серии, которой принадлежит измерение. */
    public long sessionId;
    /** Номер измерения в серии от 1 до 10. */
    public final int runNumber;
    /** Время одного умножения матриц в наносекундах. */
    public final long durationNs;
    /** Снимок состояния непосредственно перед измерением. */
    public final DeviceState before;
    /** Снимок состояния непосредственно после измерения. */
    public final DeviceState after;

    /** Создаёт измерение с номером повтора, длительностью в наносекундах и обязательными снимками до и после. */
    public Measurement(int runNumber, long durationNs, DeviceState before, DeviceState after) {
        this.runNumber = runNumber;
        this.durationNs = durationNs;
        this.before = Objects.requireNonNull(before);
        this.after = Objects.requireNonNull(after);
    }
}
