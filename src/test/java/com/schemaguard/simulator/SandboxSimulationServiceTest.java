package com.schemaguard.simulator;

import com.schemaguard.dto.SimulationMetrics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SandboxSimulationServiceTest {

    private static final String SCHEMA =
            "CREATE TABLE orders (id SERIAL PRIMARY KEY, user_id INT, status VARCHAR(20), total DECIMAL);";

    private final SandboxSimulationService sandbox = new SandboxSimulationService(
            new SyntheticDataSeeder(), new VirtualThreadLoadGenerator(), new PostgresLockTelemetry());

    @Test
    void concurrentIndexDoesNotBlockUsers() {
        SimulationMetrics normal = sandbox.simulate(SCHEMA, "orders", 300_000,
                "CREATE INDEX idx_user ON orders(user_id);");
        SimulationMetrics concurrent = sandbox.simulate(SCHEMA, "orders", 300_000,
                "CREATE INDEX CONCURRENTLY idx_user ON orders(user_id);");

        System.out.println("Normal:     " + normal);
        System.out.println("Concurrent: " + concurrent);

        assertTrue(normal.blockedConcurrentQueries() > 0);
        assertEquals(0, concurrent.blockedConcurrentQueries());
    }
}