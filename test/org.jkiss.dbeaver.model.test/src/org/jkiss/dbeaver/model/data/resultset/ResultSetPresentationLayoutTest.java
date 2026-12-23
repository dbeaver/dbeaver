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

import com.google.gson.Gson;
import org.jkiss.dbeaver.model.data.resultset.ResultSetPresentationLayout.Edge;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

class ResultSetPresentationLayoutTest {

    private final ResultSetPresentationLayout grid = new ResultSetPresentationLayout("grid");

    @Test
    void selectingAnOpenPresentationKeepsOnlyThatPane() {
        var pair = grid.open("chart", Edge.RIGHT);
        Assertions.assertEquals(grid, pair.selectOnly("grid"));
        Assertions.assertEquals(new ResultSetPresentationLayout("chart"), pair.selectOnly("chart"));

        var nested = pair.resize(pair, 0, 0.7).open("text", Edge.TOP);
        Assertions.assertEquals(grid, nested.selectOnly("grid"));
        Assertions.assertEquals(new ResultSetPresentationLayout("text"), nested.selectOnly("text"));
    }

    @Test
    void selectingAnInactivePresentationReplacesTheLayoutAndSelectingItAgainKeepsItOpen() {
        var text = grid.open("chart", Edge.RIGHT).selectOnly("text");
        Assertions.assertEquals(new ResultSetPresentationLayout("text"), text);
        Assertions.assertSame(text, text.selectOnly("text"));
    }

    @Test
    void rearrangingAndClosingPanesPreservesTheRemainingLayout() {
        var split = grid.open("chart", Edge.RIGHT);
        var withText = split.open("text", Edge.BOTTOM);
        var moved = withText.move("chart", Edge.TOP);
        Assertions.assertEquals(List.of("chart", "grid", "text"),
            moved.children().stream().map(ResultSetPresentationLayout::id).toList());
        Assertions.assertEquals(moved, moved.move("chart", Edge.TOP));
        var withoutText = moved.close("text");
        Assertions.assertEquals(grid.open("chart", Edge.TOP), withoutText);
        Assertions.assertEquals(split, withoutText.move("chart", Edge.RIGHT));
        Assertions.assertEquals(grid, withoutText.close("chart"));
    }

    @Test
    void opensAtOuterEdgeOfEntireBlock() {
        var stack = grid.open("text", Edge.BOTTOM);
        var right = stack.open("chart", Edge.RIGHT);
        Assertions.assertTrue(right.horizontal());
        Assertions.assertEquals(stack, right.children().getFirst());
        Assertions.assertEquals("chart", right.children().getLast().id());
        Assertions.assertEquals(stack, stack.open("chart", Edge.LEFT).children().getLast());

        var row = grid.open("text", Edge.LEFT);
        var top = row.open("chart", Edge.TOP);
        Assertions.assertFalse(top.horizontal());
        Assertions.assertEquals(row, top.children().getLast());
        Assertions.assertEquals(row, row.open("chart", Edge.BOTTOM).children().getFirst());
    }

    @Test
    void sharesSpaceOnSameAxisAndKeepsExistingProportions() {
        var pair = grid.open("text", Edge.BOTTOM);
        var resized = pair.resize(pair, 0, 0.75);
        var stack = resized.open("chart", Edge.TOP);
        Assertions.assertEquals(3, stack.children().size());
        Assertions.assertEquals(1d / 3, stack.children().getFirst().weight() / stack.totalWeight(), 1e-9);
        Assertions.assertEquals(3d, stack.children().get(1).weight() / stack.children().get(2).weight(), 1e-9);
        Assertions.assertEquals(resized, stack.close("chart"));
        Assertions.assertEquals(pair, pair.resize(pair, 0, 0));
        Assertions.assertEquals(pair, pair.resize(pair, 0, Double.NaN));
    }

    @Test
    void movesOneStepWithWeightOrAcrossEntireBlock() {
        var stack = grid.open("text", Edge.BOTTOM);
        var layout = stack.open("chart", Edge.RIGHT).resize(stack, 0, 0.25);
        var moved = layout.move("text", Edge.TOP);
        var first = moved.children().getFirst().children().getFirst();
        Assertions.assertEquals("text", first.id());
        Assertions.assertEquals(1.5, first.weight());
        Assertions.assertEquals(layout, moved.move("text", Edge.BOTTOM));
        Assertions.assertEquals(layout, layout.move("grid", Edge.TOP));
        Assertions.assertEquals(layout, layout.move("chart", Edge.RIGHT));
        var flat = layout.move("text", Edge.RIGHT);
        Assertions.assertEquals(List.of("grid", "chart", "text"), flat.children().stream().map(ResultSetPresentationLayout::id).toList());
        Assertions.assertEquals("chart", layout.move("chart", Edge.LEFT).children().getFirst().id());
    }

    @Test
    void retainsAtLeastOnePaneAndNeverDuplicatesAnOpenFormat() {
        for (var edge : Edge.values()) {
            Assertions.assertEquals(grid, grid.move("grid", edge));
            Assertions.assertEquals(grid, grid.open("grid", edge));
            var pair = grid.open("text", edge);
            Assertions.assertEquals(pair, pair.open("text", edge));
            Assertions.assertEquals(grid, pair.close("text"));
        }
        Assertions.assertEquals(grid, grid.close("grid"));
    }

    @Test
    void restoresNestedLayoutAndPrunesUnavailableFormatsWithoutLosingParentSizes() {
        var layout = grid.open("text", Edge.BOTTOM).open("chart", Edge.RIGHT);
        layout = layout.resize(layout, 0, 0.8);
        layout = layout.resize(layout.children().getFirst(), 0, 0.25);
        var gson = new Gson();
        var restored = gson.fromJson(gson.toJson(layout), ResultSetPresentationLayout.class);
        Assertions.assertEquals(layout, restored);
        var filtered = restored.retain(Set.of("grid", "chart")::contains);
        Assertions.assertNotNull(filtered);
        Assertions.assertEquals("grid", filtered.children().getFirst().id());
        Assertions.assertEquals(1.6, filtered.children().getFirst().weight());
        Assertions.assertEquals(grid, restored.retain("grid"::equals));
        Assertions.assertNull(restored.retain(id -> false));
    }

    @Test
    void restoresOnlyOneCopyOfEachFormatAndRejectsInvalidWeights() {
        var duplicate = new ResultSetPresentationLayout(null, false, 1, List.of(grid, grid));
        Assertions.assertEquals(grid, duplicate.retain(new HashSet<>(Set.of("grid"))::remove));
        for (double weight : new double[] {-1, 0, Double.NaN, Double.POSITIVE_INFINITY}) {
            Assertions.assertThrows(IllegalArgumentException.class,
                () -> new ResultSetPresentationLayout("grid", false, weight, List.of()));
        }
        Assertions.assertThrows(IllegalArgumentException.class, () -> new ResultSetPresentationLayout(null, true, 1, List.of(grid)));
    }

    @Test
    void preservesNeighborsWhenChangingDirectionOrClosingTheNewPane() {
        for (var first : Edge.values()) {
            var pair = grid.open("text", first);
            pair = pair.resize(pair, 0, 0.7);
            for (var second : Edge.values()) {
                var layout = pair.open("chart", second);
                Assertions.assertEquals(pair, layout.close("chart"));
                for (var move : Edge.values()) {
                    var moved = layout.move("chart", move);
                    Assertions.assertEquals(pair, moved.close("chart"));
                }
            }
        }
    }

    @Test
    void resizingOnePairLeavesOtherChildrenAndOuterWeightsAlone() {
        var stack = grid.open("text", Edge.BOTTOM).open("document", Edge.BOTTOM);
        var layout = stack.open("chart", Edge.LEFT);
        var changed = layout.resize(stack, 1, 0.1);
        Assertions.assertEquals(layout.children().getFirst(), changed.children().getFirst());
        var changedStack = changed.children().getLast();
        Assertions.assertEquals(stack.children().getFirst(), changedStack.children().getFirst());
        Assertions.assertEquals(stack.totalWeight(), changedStack.totalWeight(), 1e-9);
        Assertions.assertEquals(layout, changed.resize(changedStack, 1, 0.5));
    }

    @Test
    void canMoveAcrossJoinedRowsAfterClosingAnIntermediateSplit() {
        var row = grid.open("text", Edge.RIGHT);
        var nested = row.resize(row, 0, 0.75).open("chart", Edge.TOP).open("document", Edge.RIGHT);
        var joined = nested.close("chart");
        Assertions.assertEquals(List.of("grid", "text", "document"),
            joined.children().stream().map(ResultSetPresentationLayout::id).toList());
        Assertions.assertEquals(0.375, joined.children().getFirst().weight() / joined.totalWeight());
        Assertions.assertEquals(0.5, joined.children().getLast().weight() / joined.totalWeight());
        Assertions.assertEquals("text", joined.move("text", Edge.RIGHT).children().getLast().id());
    }

    @Test
    void supportsAdditionalContributedFormatsWithoutAFixedLimit() {
        var layout = grid;
        for (int i = 0; i < 24; i++) {
            layout = layout.open("format" + i, Edge.values()[i % 4]);
        }
        for (int i = 0; i < 24; i++) {
            Assertions.assertTrue(layout.contains("format" + i));
            layout = layout.close("format" + i);
        }
        Assertions.assertEquals(grid, layout);
    }
}
