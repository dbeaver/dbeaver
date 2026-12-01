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

import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.RGB;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.jkiss.code.NotNull;

import java.util.List;
import java.util.Random;

final class SnowflakePainter implements Painter {
    private final SnowflakeSimulation simulation;
    private final SnowflakeAtlas atlas;
    private final Rectangle[][] clips;

    public SnowflakePainter(@NotNull Display display) {
        this.atlas = SnowflakeAtlas.generate(
            display,
            List.of(
                SnowflakeIcons.FLAKE_1,
                SnowflakeIcons.FLAKE_2,
                SnowflakeIcons.FLAKE_3,
                SnowflakeIcons.FLAKE_4,
                SnowflakeIcons.FLAKE_5,
                SnowflakeIcons.FLAKE_6,
                SnowflakeIcons.FLAKE_7,
                SnowflakeIcons.FLAKE_8,
                SnowflakeIcons.FLAKE_9,
                SnowflakeIcons.FLAKE_10,
                SnowflakeIcons.FLAKE_11,
                SnowflakeIcons.FLAKE_12
            ),
            new RGB(204, 0.70f, 0.80f),
            40,
            8,
            4
        );
        this.clips = new Rectangle[atlas.count()][atlas.mips()];
        for (int type = 0; type < atlas.count(); type++) {
            for (int mip = 0; mip < atlas.mips(); mip++) {
                clips[type][mip] = atlas.getClip(type, mip);
            }
        }
        int[] sizes = new int[atlas.mips()];
        for (int mip = 0; mip < sizes.length; mip++) {
            sizes[mip] = atlas.getSize(mip);
        }
        this.simulation = new SnowflakeSimulation(new Random(), atlas.count(), sizes);
    }

    @Override
    public void paint(@NotNull GC gc) {
        Rectangle clipping = gc.getClipping();
        if (clipping.isEmpty()) {
            return;
        }
        for (SnowflakeSimulation.Particle particle : simulation.particles()) {
            paint(gc, clipping, particle);
        }
    }

    private void paint(@NotNull GC gc, @NotNull Rectangle clipping, @NotNull SnowflakeSimulation.Particle particle) {
        Rectangle clip = clips[particle.type][particle.mip];
        int x = (int) particle.x();
        int y = (int) particle.y();
        if (!clipping.intersects(x, y, clip.width, clip.height)) {
            return;
        }
        gc.drawImage(
            atlas.image(),
            clip.x,
            clip.y,
            clip.width,
            clip.height,
            x,
            y,
            clip.width,
            clip.height
        );
    }

    @Override
    public void update(int width, int height, double dt) {
        simulation.resize(width, height);
        simulation.update(dt);
    }

    @Override
    public void reset(int width, int height) {
        simulation.resize(width, height);
    }

    @Override
    public void dispose() {
        simulation.resize(0, 0);
        atlas.dispose();
    }
}
