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

/**
 * Measures elapsed animation time without including intervals spent paused.
 * Timestamps are supplied by the caller's monotonic clock in nanoseconds.
 */
final class AnimationClock {
    private long frameTime;
    private boolean paused = true;

    void pause() {
        paused = true;
    }

    double advance(long currentTime) {
        double elapsed = paused ? 0 : (currentTime - frameTime) / 1e9;
        frameTime = currentTime;
        paused = false;
        return elapsed;
    }
}
