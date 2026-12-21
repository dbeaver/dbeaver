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
package org.jkiss.dbeaver.ext.firebird.model.plan;

import org.jkiss.code.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class FireBirdDetailedPlanParser {

    private static final String NODE_PREFIX = "-> ";

    private record PlanLevel(int indent, @NotNull FireBirdPlanNode node) {
    }

    @NotNull
    public List<FireBirdPlanNode> parse(@NotNull List<String> lines) {
        List<FireBirdPlanNode> roots = new ArrayList<>();
        Deque<PlanLevel> path = new ArrayDeque<>();
        for (String line : lines) {
            String text = line.stripLeading();
            if (text.isEmpty()) {
                continue;
            }
            int indent = line.length() - text.length();
            if (indent == 0) {
                FireBirdPlanNode root = new FireBirdPlanNode(null, text);
                roots.add(root);
                path.clear();
                path.push(new PlanLevel(indent, root));
            } else if (text.startsWith(NODE_PREFIX) && !path.isEmpty()) {
                // The nearest preceding node with less indentation is the parent.
                while (path.peek().indent() >= indent) {
                    path.pop();
                }
                FireBirdPlanNode parent = path.peek().node();
                FireBirdPlanNode child = new FireBirdPlanNode(parent, text.substring(NODE_PREFIX.length()));
                parent.getNested().add(child);
                path.push(new PlanLevel(indent, child));
            }
        }
        return roots;
    }
}
