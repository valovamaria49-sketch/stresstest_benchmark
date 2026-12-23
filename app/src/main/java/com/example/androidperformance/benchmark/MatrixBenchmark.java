package com.example.androidperformance.benchmark;

import android.os.SystemClock;

import java.util.Random;

/** Создаёт одинаковые матрицы и измеряет продолжительность их умножения. Контрольная сумма используется вне измеряемого интервала. */
public final class MatrixBenchmark {
    /** Размер квадратных матриц версии 1. Обе стороны содержат 384 элемента. */
    private static final int MATRIX_SIZE = 384;
    /** Версия алгоритма нагрузки. Используется, чтобы сравнивать результаты только одинакового теста. */
    public static final int VERSION = 1;

    private final int[][] a = new int[MATRIX_SIZE][MATRIX_SIZE];
    private final int[][] b = new int[MATRIX_SIZE][MATRIX_SIZE];
    private final int[][] c = new int[MATRIX_SIZE][MATRIX_SIZE];
    private volatile long checksum;

    /** Создаёт матрицы фиксированного размера и заполняет их воспроизводимой последовательностью чисел с начальным значением 42. */
    public MatrixBenchmark() {
        Random random = new Random(42);
        for (int i = 0; i < MATRIX_SIZE; i++) {
            for (int j = 0; j < MATRIX_SIZE; j++) {
                a[i][j] = random.nextInt(100);
                b[i][j] = random.nextInt(100);
            }
        }
    }

    /** Измеряет только время умножения матриц через системный монотонный таймер. Затем рассчитывает контрольную сумму и возвращает время в наносекундах. */
    public long measure() {
        long start = SystemClock.elapsedRealtimeNanos();
        multiply();
        long duration = SystemClock.elapsedRealtimeNanos() - start;
        checksum = computeChecksum();
        return duration;
    }

    /** Перемножает матрицы A и B тремя циклами и полностью записывает результат в матрицу C. */
    private void multiply() {
        for (int i = 0; i < MATRIX_SIZE; i++) {
            for (int j = 0; j < MATRIX_SIZE; j++) {
                int sum = 0;
                for (int k = 0; k < MATRIX_SIZE; k++) {
                    sum += a[i][k] * b[k][j];
                }
                c[i][j] = sum;
            }
        }
    }

    /** Складывает все элементы матрицы результата в long, чтобы результат вычислений использовался вне замера. */
    private long computeChecksum() {
        long sum = 0;
        for (int[] row : c) {
            for (int value : row) {
                sum += value;
            }
        }
        return sum;
    }
}
