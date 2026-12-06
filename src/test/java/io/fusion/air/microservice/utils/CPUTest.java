package io.fusion.air.microservice.utils;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test for the Java 17 migration: CPU used to reflect into JDK-internal classes,
 * which strong encapsulation blocks, so every metric silently fell back to 0.
 */
class CPUTest {

    @Test
    void osMetricsAreReadable() {
        assertThat(CPU.getTotalPhysicalMemorySize()).isPositive();
        assertThat(CPU.getFreePhysicalMemorySize()).isPositive();
        assertThat(CPU.getOpenFileDescriptorCount()).isPositive();
    }
}
