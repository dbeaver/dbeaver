package org.jkiss.dbeaver.ext.firebird.model.plan;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class FireBirdDetailedPlanParser {

    private static final String NODE_PREFIX = "-> ";
    public static final int CHILD_INDENT_STEP = 4;

    public FireBirdPlanNode parse(List<String> lines) {

        List<FireBirdPlanNode> nodes = new ArrayList<>(lines.size());
        Map<FireBirdPlanNode, Integer> nodeIndents = new IdentityHashMap<>();
        FireBirdPlanNode rootNode = null;
        FireBirdPlanNode curNode = null;
        FireBirdPlanNode curParentNode = null;
        int curIndent = 0;
        for (String line : lines) {
            int lineIndent = 0;
            for (int i = lineIndent; i < line.length(); i++) {
                if (line.charAt(i) != ' ') {
                    break;
                }
                lineIndent++;
            }
            if (curIndent == 0 && lineIndent == 0) {
                // Root node
                curParentNode = curNode = rootNode = new FireBirdPlanNode(null, line);
                nodes.add(curNode);
                nodeIndents.put(curNode, lineIndent);
            } else if (lineIndent >= curIndent) {
                // Child node
                if (line.substring(lineIndent).startsWith(NODE_PREFIX)) {
                    //log.debug("New child " + line);
                    if (lineIndent > nodeIndents.get(curNode)) {
                        curParentNode = curNode;
                    }
                    curNode = new FireBirdPlanNode(curParentNode, line.substring(lineIndent + NODE_PREFIX.length()));
                    curParentNode.getNested().add(curNode);
                    nodes.add(0,curNode); // add at the beginning since search for parent nodes goes up the list
                    nodeIndents.put(curNode, lineIndent);
                } else  {
                    // unexpected line, ignore
                }
                curIndent = lineIndent;
            } else if (lineIndent < curIndent) {
                if (lineIndent == 0) {
                    // Trailing plan statuses
                } else {
                    if (lineIndent < nodeIndents.get(curNode)) {
                        //need find upper parent
                        curParentNode =  rootNode;
                        for(int i = 0;i<nodes.size();i++) {
                            if(nodeIndents.get(nodes.get(i)) == lineIndent - CHILD_INDENT_STEP) {
                                curParentNode = nodes.get(i);
                                break;
                            }
                        }
                    }
                    if (line.substring(lineIndent).startsWith(NODE_PREFIX)) {
                        curNode = new FireBirdPlanNode(curParentNode, line.substring(lineIndent + NODE_PREFIX.length()));
                        curParentNode.getNested().add(curNode);
                        nodes.add(0,curNode); // add at the beginning since search for parent nodes goes up the list
                        nodeIndents.put(curNode, lineIndent);
                    }
                }
                curIndent = lineIndent;
            }
        }
        return rootNode;
    }


}
