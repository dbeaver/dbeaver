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
package org.jkiss.dbeaver.model.data.resultset;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * A presentation or a split of other presentations. Weights are relative to siblings,
 * so removing a pane does not change the proportions of the remaining panes.
 */
public record ResultSetPresentationLayout(
    @Nullable String id,
    boolean horizontal,
    double weight,
    @NotNull List<ResultSetPresentationLayout> children
) {
    public enum Edge {
        TOP(false, true), BOTTOM(false, false), LEFT(true, true), RIGHT(true, false);

        private final boolean horizontal;
        private final boolean before;

        Edge(boolean horizontal, boolean before) {
            this.horizontal = horizontal;
            this.before = before;
        }
    }

    public ResultSetPresentationLayout {
        children = List.copyOf(children);
        if (!(weight > 0) || !Double.isFinite(weight) ||
            (id == null ? children.size() < 2 : id.isBlank() || !children.isEmpty())) {
            throw new IllegalArgumentException("Invalid presentation layout");
        }
    }

    public ResultSetPresentationLayout(@NotNull String id) {
        this(id, false, 1, List.of());
    }

    public boolean contains(@NotNull String presentationId) {
        return presentationId.equals(id) || children.stream().anyMatch(child -> child.contains(presentationId));
    }

    @NotNull
    private ResultSetPresentationLayout withWeight(double newWeight) {
        return new ResultSetPresentationLayout(id, horizontal, newWeight, children);
    }

    public double totalWeight() {
        return children.stream().mapToDouble(ResultSetPresentationLayout::weight).sum();
    }

    @NotNull
    public ResultSetPresentationLayout selectOnly(@NotNull String presentationId) {
        return presentationId.equals(id) ? this : new ResultSetPresentationLayout(presentationId);
    }

    @NotNull
    public ResultSetPresentationLayout open(@NotNull String presentationId, @NotNull Edge edge) {
        if (contains(presentationId)) {
            return this;
        }
        // Split the whole result, never just the focused pane.
        var pane = new ResultSetPresentationLayout(presentationId);
        if (id != null || horizontal != edge.horizontal) {
            var block = withWeight(1);
            return new ResultSetPresentationLayout(null, edge.horizontal, weight,
                edge.before ? List.of(pane, block) : List.of(block, pane));
        }
        var parts = new ArrayList<>(children);
        parts.add(edge.before ? 0 : parts.size(), pane.withWeight(totalWeight() / parts.size()));
        return new ResultSetPresentationLayout(null, horizontal, weight, parts);
    }

    @Nullable
    public ResultSetPresentationLayout retain(@NotNull Predicate<String> available) {
        if (id != null) {
            return available.test(id) ? this : null;
        }
        var parts = new ArrayList<ResultSetPresentationLayout>();
        for (var child : children) {
            var retained = child.retain(available);
            if (retained == null) {
                continue;
            }
            // Closing a perpendicular split can leave two rows or columns on the same axis.
            // Join them so a pane can move past the old boundary without changing its share of space.
            if (retained.id == null && retained.horizontal == horizontal) {
                double total = retained.totalWeight();
                for (var part : retained.children) {
                    parts.add(part.withWeight(retained.weight * (part.weight / total)));
                }
            } else {
                parts.add(retained);
            }
        }
        return switch (parts.size()) {
            case 0 -> null;
            case 1 -> parts.getFirst().withWeight(weight);
            default -> new ResultSetPresentationLayout(null, horizontal, weight, parts);
        };
    }

    @NotNull
    public ResultSetPresentationLayout close(@NotNull String presentationId) {
        var remaining = retain(key -> !key.equals(presentationId));
        return remaining == null ? this : remaining;
    }

    @NotNull
    public ResultSetPresentationLayout move(@NotNull String presentationId, @NotNull Edge edge) {
        var group = parentOf(presentationId);
        if (group == null) {
            return this;
        }
        if (group.horizontal != edge.horizontal) {
            return close(presentationId).open(presentationId, edge);
        }
        var parts = new ArrayList<>(group.children);
        int index = 0;
        while (!presentationId.equals(parts.get(index).id)) {
            index++;
        }
        int neighbor = index + (edge.before ? -1 : 1);
        if (neighbor < 0 || neighbor >= parts.size()) {
            return this;
        }
        Collections.swap(parts, index, neighbor);
        return replace(group, parts);
    }

    @Nullable
    private ResultSetPresentationLayout parentOf(@NotNull String presentationId) {
        for (var child : children) {
            if (presentationId.equals(child.id)) {
                return this;
            }
            var parent = child.parentOf(presentationId);
            if (parent != null) {
                return parent;
            }
        }
        return null;
    }

    @NotNull
    public ResultSetPresentationLayout resize(@NotNull ResultSetPresentationLayout group, int index, double fraction) {
        if (!(fraction > 0 && fraction < 1)) {
            return this;
        }
        var parts = new ArrayList<>(group.children);
        var first = parts.get(index);
        var second = parts.get(index + 1);
        double sum = first.weight + second.weight;
        parts.set(index, first.withWeight(sum * fraction));
        parts.set(index + 1, second.withWeight(sum * (1 - fraction)));
        return replace(group, parts);
    }

    @NotNull
    private ResultSetPresentationLayout replace(
        @NotNull ResultSetPresentationLayout group,
        @NotNull List<ResultSetPresentationLayout> parts
    ) {
        if (id != null) {
            return this;
        }
        var updated = equals(group) ? parts : children.stream().map(child -> child.replace(group, parts)).toList();
        return new ResultSetPresentationLayout(null, horizontal, weight, updated);
    }
}
