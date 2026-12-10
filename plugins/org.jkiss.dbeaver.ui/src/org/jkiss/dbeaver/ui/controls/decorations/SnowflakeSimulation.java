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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Particle state and motion, independent of SWT resources and the animation clock.
 */
final class SnowflakeSimulation {
    private static final double DENSITY = 0.0001;
    // Bound UI-thread drawing work even on very large windows.
    private static final int MAX_PARTICLES = 300;
    private static final double MAX_TIME_STEP = 0.1;
    private static final double MIN_SPEED = 40.0;
    private static final double MAX_SPEED = 100.0;
    private static final double SPEED_VARIATION = 15.0;
    private static final double MIN_FREQUENCY = 0.1;
    private static final double MAX_FREQUENCY = 1.0;
    private static final double MIN_AMPLITUDE = 25.0;
    private static final double MAX_AMPLITUDE = 50.0;

    private final Random random;
    private final int typeCount;
    private final int[] sizes;
    private final List<Particle> particles = new ArrayList<>();
    private final List<Particle> particleView = Collections.unmodifiableList(particles);
    private int width;
    private int height;

    SnowflakeSimulation(@NotNull Random random, int typeCount, @NotNull int[] sizes) {
        this.random = random;
        this.typeCount = typeCount;
        this.sizes = sizes.clone();
    }

    @NotNull
    List<Particle> particles() {
        return particleView;
    }

    void resize(int width, int height) {
        if (this.width == width && this.height == height) {
            return;
        }
        this.width = width;
        this.height = height;
        if (width <= 0 || height <= 0) {
            particles.clear();
            return;
        }

        // Use floating-point multiplication before applying the cap to avoid integer overflow.
        int limit = (int) Math.min(MAX_PARTICLES, Math.max(1, (double) width * height * DENSITY));
        if (particles.size() > limit) {
            particles.subList(limit, particles.size()).clear();
        }
        for (Particle particle : particles) {
            if (particle.y >= height) {
                spawn(particle, true);
            } else if (particle.x < 0 || particle.x > Math.max(0, width - particle.size)) {
                // Keep unaffected flakes in place without piling displaced ones up against an edge.
                repositionHorizontally(particle);
            }
        }
        while (particles.size() < limit) {
            int type = random.nextInt(typeCount);
            int mip = random.nextInt(sizes.length);
            double depth = sizes.length == 1 ? 1 : 1.0 - mip / (double) (sizes.length - 1);
            double minSpeed = MIN_SPEED + depth * (MAX_SPEED - MIN_SPEED - SPEED_VARIATION);
            Particle particle = new Particle(
                type,
                mip,
                sizes[mip],
                random.nextDouble(minSpeed, minSpeed + SPEED_VARIATION),
                random.nextDouble(MIN_FREQUENCY, MAX_FREQUENCY),
                random.nextDouble(MIN_AMPLITUDE, MAX_AMPLITUDE)
            );
            spawn(particle, true);
            particles.add(particle);
        }
    }

    void update(double deltaTime) {
        if (deltaTime <= 0 || !Double.isFinite(deltaTime)) {
            return;
        }
        // Decorative animation should not catch up after a UI stall or system suspend.
        double dt = Math.min(deltaTime, MAX_TIME_STEP);
        for (Particle particle : particles) {
            particle.phase += particle.frequency * dt;
            particle.x = particle.originX + particle.amplitude * Math.sin(particle.phase);
            particle.y += particle.speed * dt;
            if (particle.y >= height) {
                spawn(particle, false);
            }
        }
    }

    private void spawn(@NotNull Particle particle, boolean insideViewport) {
        particle.phase = random.nextDouble(Math.PI * 2);
        repositionHorizontally(particle);
        // Seed the viewport immediately, but recycle falling flakes just above its top edge.
        particle.y = insideViewport ? random.nextDouble() * Math.max(0, height - particle.size) : -particle.size;
    }

    private void repositionHorizontally(@NotNull Particle particle) {
        particle.x = random.nextDouble() * Math.max(0, width - particle.size);
        particle.originX = particle.x - particle.amplitude * Math.sin(particle.phase);
    }

    static final class Particle {
        final int type;
        final int mip;
        final int size;
        private final double speed;
        private final double frequency;
        private final double amplitude;
        private double originX;
        private double phase;
        private double x;
        private double y;

        private Particle(int type, int mip, int size, double speed, double frequency, double amplitude) {
            this.type = type;
            this.mip = mip;
            this.size = size;
            this.speed = speed;
            this.frequency = frequency;
            this.amplitude = amplitude;
        }

        double x() {
            return x;
        }

        double y() {
            return y;
        }
    }
}
