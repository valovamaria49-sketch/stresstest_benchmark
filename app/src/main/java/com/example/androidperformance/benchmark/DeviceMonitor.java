package com.example.androidperformance.benchmark;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.util.Log;

import com.example.androidperformance.model.DeviceState;

/** Получает состояние устройства из системных служб Android и преобразует его в снимок DeviceState. */
public final class DeviceMonitor {
    private final PowerManager powerManager;
    private final ActivityManager activityManager;

    /** Получает системные службы питания и памяти через контекст приложения. */
    public DeviceMonitor(Context context) {
        Context application = context.getApplicationContext();
        powerManager = application.getSystemService(PowerManager.class);
        activityManager = application.getSystemService(ActivityManager.class);
    }

    /** Собирает тепловой статус, энергосбережение и данные RAM. При недоступности показателя сохраняет Unknown или null. */
    public DeviceState capture() {
        String thermal = "Unknown";
        String power = "Unknown";
        String lowMemory = "Unknown";
        Long available = null;
        Long total = null;
        Long threshold = null;

        if (powerManager != null) {
            try {
                thermal = thermalLabel(powerManager.getCurrentThermalStatus());
            } catch (RuntimeException error) {
                Log.w("DeviceMonitor", "Thermal status unavailable", error);
            }
            try {
                power = powerManager.isPowerSaveMode() ? "On" : "Off";
            } catch (RuntimeException error) {
                Log.w("DeviceMonitor", "Power saving status unavailable", error);
            }
        }
        if (activityManager != null) {
            try {
                ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
                activityManager.getMemoryInfo(info);
                available = info.availMem >= 0 ? info.availMem : null;
                total = info.totalMem > 0 ? info.totalMem : null;
                threshold = info.threshold > 0 ? info.threshold : null;
                lowMemory = info.lowMemory ? "Yes" : "No";
            } catch (RuntimeException error) {
                Log.w("DeviceMonitor", "Memory information unavailable", error);
            }
        }
        return new DeviceState(thermal, power, lowMemory, available, total, threshold);
    }

    /** Преобразует числовой тепловой статус Android в строковую категорию, пригодную для хранения в базе. */
    private String thermalLabel(int status) {
        switch (status) {
            case PowerManager.THERMAL_STATUS_NONE: return "Normal";
            case PowerManager.THERMAL_STATUS_LIGHT: return "Light";
            case PowerManager.THERMAL_STATUS_MODERATE: return "Moderate";
            case PowerManager.THERMAL_STATUS_SEVERE: return "Severe";
            case PowerManager.THERMAL_STATUS_CRITICAL: return "Critical";
            case PowerManager.THERMAL_STATUS_EMERGENCY: return "Emergency";
            case PowerManager.THERMAL_STATUS_SHUTDOWN: return "Shutdown";
            default: return "Unknown";
        }
    }
}
