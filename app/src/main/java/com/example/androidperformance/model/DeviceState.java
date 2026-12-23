package com.example.androidperformance.model;

/** Неизменяемый снимок системных условий устройства. Хранит тепловой статус, энергосбережение и исходные показатели RAM в байтах. */
public final class DeviceState {
    /** Тепловой статус системы, например Normal или Severe. */
    public final String thermalStatus;
    /** Состояние энергосбережения: On, Off или Unknown. */
    public final String powerSave;
    /** Вычисленная категория доступной памяти: High, Medium, Low или Unknown. */
    public final String memoryGroup;
    /** Системный признак нехватки памяти: Yes, No или Unknown. */
    public final String lowMemory;
    /** Доступная системе RAM в байтах; null означает отсутствие данных. */
    public final Long availableRamBytes;
    /** Общий объём системной RAM в байтах; null означает отсутствие данных. */
    public final Long totalRamBytes;
    /** Системный порог нехватки RAM в байтах; null означает отсутствие данных. */
    public final Long thresholdBytes;

    /** Создаёт снимок из системных показателей. Отсутствующие строки заменяются на Unknown, категория RAM вычисляется из сырых данных. */
    public DeviceState(String thermalStatus, String powerSave, String lowMemory,
                       Long availableRamBytes, Long totalRamBytes, Long thresholdBytes) {
        this.thermalStatus = thermalStatus == null ? "Unknown" : thermalStatus;
        this.powerSave = powerSave == null ? "Unknown" : powerSave;
        this.lowMemory = lowMemory == null ? "Unknown" : lowMemory;
        this.availableRamBytes = availableRamBytes;
        this.totalRamBytes = totalRamBytes;
        this.thresholdBytes = thresholdBytes;
        this.memoryGroup = classifyMemory(availableRamBytes, thresholdBytes, this.lowMemory);
    }

    /** Определяет High, Medium, Low или Unknown по доступным байтам, порогу Android и признаку нехватки памяти. При Yes возвращает Low, при No сравнивает доступную память с удвоенным порогом. */
    public static String classifyMemory(Long available, Long threshold, String low) {
        if ("Yes".equals(low)) {
            return "Low";
        }
        if (!"No".equals(low) || available == null || threshold == null
                || available < 0 || threshold <= 0) {
            return "Unknown";
        }

        // Сравниваем с удвоенным порогом без риска переполнения long.
        if (available - threshold > threshold) {
            return "High";
        }
        return "Medium";
    }
}
