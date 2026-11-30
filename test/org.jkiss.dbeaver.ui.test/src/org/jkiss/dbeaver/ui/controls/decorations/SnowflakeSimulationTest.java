/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.dbeaver.ui.controls.decorations;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.controls.decorations.SnowflakeSimulation.Particle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnowflakeSimulationTest {
    private static final int[] SIZES = {32, 16, 8};
    private static final int TYPE_COUNT = 3;
    private static final double EPSILON = 1e-8;

    @Test
    void populatesVisibleViewportImmediately() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(1000, 1000);

        assertEquals(100, simulation.particles().size());
        assertVisible(simulation, 1000, 1000);
        for (Particle particle : simulation.particles()) {
            assertTrue(particle.type >= 0 && particle.type < TYPE_COUNT);
            assertTrue(particle.mip >= 0 && particle.mip < SIZES.length);
            assertEquals(SIZES[particle.mip], particle.size);
        }
    }

    @Test
    void identicalResizePreservesParticlesAndTheirMotion() {
        SnowflakeSimulation actual = simulation();
        SnowflakeSimulation expected = simulation();
        actual.resize(1000, 1000);
        expected.resize(1000, 1000);
        actual.update(0.05);
        expected.update(0.05);
        List<Snapshot> before = snapshot(actual);

        actual.resize(1000, 1000);
        assertEquals(before, snapshot(actual));
        actual.update(0.05);
        expected.update(0.05);
        assertPositionsEqual(expected, actual);
    }

    @Test
    void shrinkRemovesExcessParticlesImmediately() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(1000, 1000);
        List<Snapshot> before = snapshot(simulation);

        // A taller, narrower viewport reduces density without vertically recycling survivors.
        simulation.resize(250, 2000);

        assertEquals(50, simulation.particles().size());
        for (int i = 0; i < simulation.particles().size(); i++) {
            Particle particle = simulation.particles().get(i);
            assertSame(before.get(i).particle(), particle);
            assertEquals(before.get(i).y(), particle.y());
        }
        assertVisible(simulation, 250, 2000);
    }

    @Test
    void resizeRehomesOutOfBoundsParticlesWithoutChangingPopulation() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(1000, 1000);
        List<Snapshot> before = snapshot(simulation);
        assertTrue(before.stream().anyMatch(p -> p.x() > 100 - p.particle().size));

        simulation.resize(100, 10000);
        assertEquals(before.size(), simulation.particles().size());
        for (int i = 0; i < before.size(); i++) {
            Particle particle = simulation.particles().get(i);
            assertSame(before.get(i).particle(), particle);
            if (before.get(i).x() <= 100 - particle.size) {
                assertEquals(before.get(i).x(), particle.x());
            }
            assertEquals(before.get(i).y(), particle.y());
        }
        assertVisible(simulation, 100, 10000);

        before = snapshot(simulation);
        assertTrue(before.stream().anyMatch(p -> p.y() >= 100));
        simulation.resize(10000, 100);
        assertEquals(before.size(), simulation.particles().size());
        for (int i = 0; i < before.size(); i++) {
            Particle particle = simulation.particles().get(i);
            assertSame(before.get(i).particle(), particle);
            if (before.get(i).y() < 100) {
                assertEquals(before.get(i).x(), particle.x());
                assertEquals(before.get(i).y(), particle.y());
            } else {
                assertTrue(particle.y() >= 0 && particle.y() <= 100 - particle.size);
            }
        }
    }

    @Test
    void growthPreservesExistingParticlesAndImmediatelyAddsVisibleOnes() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(1000, 1000);
        List<Snapshot> before = snapshot(simulation);

        simulation.resize(2000, 1000);

        assertEquals(200, simulation.particles().size());
        assertEquals(before, snapshot(simulation).subList(0, before.size()));
        assertVisible(simulation, 2000, 1000);
    }

    @Test
    void invalidDimensionsClearPopulationAndAllowRecovery() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(1000, 1000);
        int[][] dimensions = {{0, 1000}, {1000, 0}, {0, 0}, {-1, 1000}, {1000, -1}, {-1, -1}};
        for (int[] size : dimensions) {
            simulation.resize(size[0], size[1]);
            assertTrue(simulation.particles().isEmpty());
            simulation.update(0.1);
            assertTrue(simulation.particles().isEmpty());

            simulation.resize(1, 1);
            assertEquals(1, simulation.particles().size());
            assertVisible(simulation, 1, 1);
            simulation.resize(1000, 1000);
            assertEquals(100, simulation.particles().size());
            assertVisible(simulation, 1000, 1000);
        }
    }

    @Test
    void populationIsCappedEvenWhenIntegerAreaWouldOverflow() {
        SnowflakeSimulation simulation = simulation();
        int[][] dimensions = {{2000, 2000}, {65536, 65536}, {Integer.MAX_VALUE, Integer.MAX_VALUE}};
        for (int[] size : dimensions) {
            simulation.resize(0, 0);
            simulation.resize(size[0], size[1]);
            assertEquals(300, simulation.particles().size());
            assertVisible(simulation, size[0], size[1]);
        }
    }

    @Test
    void movementIsCappedAtOneHundredMilliseconds() {
        for (double deltaTime : new double[] {0.1, 1, Double.MAX_VALUE}) {
            SnowflakeSimulation expected = simulation();
            SnowflakeSimulation actual = simulation();
            expected.resize(1000, 1000);
            actual.resize(1000, 1000);
            List<Snapshot> before = snapshot(actual);

            expected.update(0.1);
            actual.update(deltaTime);

            assertPositionsEqual(expected, actual);
            for (int i = 0; i < before.size(); i++) {
                double distance = actual.particles().get(i).y() - before.get(i).y();
                assertTrue(distance > 0 && distance <= 10 + EPSILON);
            }
        }
    }

    @Test
    void nonpositiveAndNonfiniteTimeStepsLeaveStateUnchanged() {
        SnowflakeSimulation actual = simulation();
        SnowflakeSimulation expected = simulation();
        actual.resize(1000, 1000);
        expected.resize(1000, 1000);
        List<Snapshot> before = snapshot(actual);

        for (double dt : new double[] {0, -0.1, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            actual.update(dt);
            assertEquals(before, snapshot(actual));
        }
        actual.update(0.01);
        expected.update(0.01);
        assertPositionsEqual(expected, actual);
    }

    @Test
    void reachingExactBottomRecyclesParticleAboveTop() {
        // Zero-valued draws give y = 0 and speed = 85: two 100 ms steps reach y = 17 exactly.
        SnowflakeSimulation simulation = new SnowflakeSimulation(new ZeroRandom(), 1, new int[] {17});
        simulation.resize(100, 17);
        Particle particle = simulation.particles().getFirst();
        simulation.update(0.1);
        assertEquals(8.5, particle.y());

        simulation.update(0.1);

        assertEquals(1, simulation.particles().size());
        assertSame(particle, simulation.particles().getFirst());
        assertEquals(-particle.size, particle.y());
        assertTrue(particle.x() >= 0 && particle.x() <= 100 - particle.size);
        simulation.update(0.1);
        assertEquals(-8.5, particle.y());
    }

    @Test
    void speedDecreasesWithDepthAcrossMipRanges() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(2000, 2000);
        List<Snapshot> before = snapshot(simulation);
        double[][] speedRanges = {{85, 100}, {62.5, 77.5}, {40, 55}};
        boolean[] seen = new boolean[SIZES.length];

        // At most one pixel of motion keeps all initially visible particles away from recycling.
        simulation.update(0.01);

        for (Snapshot initial : before) {
            Particle particle = initial.particle();
            double speed = (particle.y() - initial.y()) / 0.01;
            assertTrue(speed >= speedRanges[particle.mip][0] - EPSILON
                && speed <= speedRanges[particle.mip][1] + EPSILON, "Speed outside mip range: " + particle.mip);
            seen[particle.mip] = true;
        }
        for (boolean mipSeen : seen) {
            assertTrue(mipSeen, "Every mip must be exercised");
        }
    }

    @Test
    void firstUpdateDoesNotJumpHorizontally() {
        SnowflakeSimulation simulation = simulation();
        simulation.resize(1000, 1000);
        List<Snapshot> before = snapshot(simulation);

        simulation.update(0.000001);

        for (Snapshot initial : before) {
            // Amplitude <= 50 and angular speed <= 1 bound horizontal speed to 50 pixels/second.
            assertEquals(initial.x(), initial.particle().x(), 0.00005 + EPSILON);
        }
    }

    @NotNull
    private static SnowflakeSimulation simulation() {
        return new SnowflakeSimulation(new Random(42), TYPE_COUNT, SIZES);
    }

    @NotNull
    private static List<Snapshot> snapshot(@NotNull SnowflakeSimulation simulation) {
        return simulation.particles().stream().map(p -> new Snapshot(p, p.x(), p.y())).toList();
    }

    private static void assertVisible(@NotNull SnowflakeSimulation simulation, int width, int height) {
        for (Particle particle : simulation.particles()) {
            assertTrue(particle.x() >= 0 && particle.x() <= Math.max(0, width - particle.size));
            assertTrue(particle.y() >= 0 && particle.y() <= Math.max(0, height - particle.size));
        }
    }

    private static void assertPositionsEqual(@NotNull SnowflakeSimulation expected, @NotNull SnowflakeSimulation actual) {
        assertEquals(expected.particles().size(), actual.particles().size());
        for (int i = 0; i < expected.particles().size(); i++) {
            assertEquals(expected.particles().get(i).x(), actual.particles().get(i).x(), EPSILON);
            assertEquals(expected.particles().get(i).y(), actual.particles().get(i).y(), EPSILON);
        }
    }

    private record Snapshot(@NotNull Particle particle, double x, double y) {
    }

    private static final class ZeroRandom extends Random {
        @Override
        public double nextDouble() {
            return 0;
        }
    }
}
