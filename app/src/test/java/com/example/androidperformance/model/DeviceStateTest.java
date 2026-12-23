package com.example.androidperformance.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** Проверяет классификацию памяти и сохранение исходных показателей в снимке устройства. */
public class DeviceStateTest {
    /** Проверяет границу между High и Medium при сравнении доступной памяти с удвоенным порогом. */
    @Test
    public void classifiesAtTwiceTheThreshold() {
        assertEquals("High", DeviceState.classifyMemory(201L, 100L, "No"));
        assertEquals("Medium", DeviceState.classifyMemory(200L, 100L, "No"));
        assertEquals("Medium", DeviceState.classifyMemory(0L, 100L, "No"));
    }

    /** Проверяет, что системный признак нехватки памяти даёт категорию Low даже при недостающих числах. */
    @Test
    public void lowMemoryFlagTakesPriority() {
        assertEquals("Low", DeviceState.classifyMemory(500L, 100L, "Yes"));
        assertEquals("Low", DeviceState.classifyMemory(null, null, "Yes"));
    }

    /** Проверяет категорию Unknown при отсутствии или некорректности данных для классификации памяти. */
    @Test
    public void unknownAndInvalidValuesAreHandled() {
        assertEquals("Unknown", DeviceState.classifyMemory(500L, 100L, "Unknown"));
        assertEquals("Unknown", DeviceState.classifyMemory(null, 100L, "No"));
        assertEquals("Unknown", DeviceState.classifyMemory(500L, null, "No"));
        assertEquals("Unknown", DeviceState.classifyMemory(500L, 0L, "No"));
        assertEquals("Unknown", DeviceState.classifyMemory(-1L, 100L, "No"));
        assertEquals("Unknown", DeviceState.classifyMemory(500L, 100L, null));
    }

    /** Проверяет сравнение больших объёмов памяти без переполнения long. */
    @Test
    public void handlesLargeByteCountsWithoutOverflow() {
        assertEquals("Medium", DeviceState.classifyMemory(Long.MAX_VALUE, Long.MAX_VALUE, "No"));
        assertEquals("High", DeviceState.classifyMemory(Long.MAX_VALUE, Long.MAX_VALUE / 2, "No"));
    }

    /** Проверяет, что снимок сохраняет исходные данные и вычисленную категорию памяти. */
    @Test
    public void snapshotRetainsRawDataAndDerivedGroup() {
        DeviceState state = new DeviceState("Severe", "On", "No", 800L, 4000L, 500L);
        assertEquals("Severe", state.thermalStatus);
        assertEquals("On", state.powerSave);
        assertEquals("Medium", state.memoryGroup);
        assertEquals("No", state.lowMemory);
        assertEquals(Long.valueOf(800), state.availableRamBytes);
        assertEquals(Long.valueOf(4000), state.totalRamBytes);
        assertEquals(Long.valueOf(500), state.thresholdBytes);

        DeviceState missing = new DeviceState(null, null, null, null, null, null);
        assertEquals("Unknown", missing.thermalStatus);
        assertEquals("Unknown", missing.powerSave);
        assertEquals("Unknown", missing.memoryGroup);
        assertNull(missing.availableRamBytes);
    }
}
