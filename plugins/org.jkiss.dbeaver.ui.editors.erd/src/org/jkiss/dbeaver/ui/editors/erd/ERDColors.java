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
package org.jkiss.dbeaver.ui.editors.erd;

import org.eclipse.swt.graphics.Color;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.struct.rdb.DBSForeignKeyModifyRule;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.editors.erd.internal.ERDUIActivator;

import java.util.Map;

public class ERDColors {

    private static final Map<DBSForeignKeyModifyRule, String> DELETE_RULE_COLOR_IDS = Map.of(
        DBSForeignKeyModifyRule.NO_ACTION, ERDUIConstants.COLOR_ERD_ARROW_COLOR_NO_ACTION,
        DBSForeignKeyModifyRule.CASCADE, ERDUIConstants.COLOR_ERD_ARROW_COLOR_CASCADE,
        DBSForeignKeyModifyRule.SET_NULL, ERDUIConstants.COLOR_ERD_ARROW_COLOR_SET_NULL,
        DBSForeignKeyModifyRule.SET_DEFAULT, ERDUIConstants.COLOR_ERD_ARROW_COLOR_SET_DEFAULT,
        DBSForeignKeyModifyRule.RESTRICT, ERDUIConstants.COLOR_ERD_ARROW_COLOR_RESTRICT
    );

    public static final String[] EXTRA_BORDER_COLORS = new String[] {
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_1,
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_2,
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_3,
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_4,
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_5,
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_6,
            ERDUIConstants.COLOR_ERD_BORDERS_COLOR_7
    };

    public static final String[] EXTRA_HEADER_COLORS = new String[] {
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_1,
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_2,
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_3,
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_4,
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_5,
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_6,
            ERDUIConstants.COLOR_ERD_HEADER_COLOR_7
    };

    public static Color getBorderColor(int index) {
        if (index >= EXTRA_BORDER_COLORS.length) {
            index = index % EXTRA_BORDER_COLORS.length;
        }
        return UIUtils.getColorRegistry().get(EXTRA_BORDER_COLORS[index]);
    }

    public static Color getHeaderColor(int index) {
        if (index >= EXTRA_HEADER_COLORS.length) {
            index = index % EXTRA_HEADER_COLORS.length;
        }
        return UIUtils.getColorRegistry().get(EXTRA_HEADER_COLORS[index]);
    }

    public static boolean isForeignKeyModifyRuleColorEnabled() {
        return ERDUIActivator.getDefault().getPreferences().getBoolean(ERDUIConstants.PREF_DIAGRAM_CHANGE_ARROW_COLORS);
    }

    @Nullable
    public static Color getForeignKeyModifyRuleColor(@Nullable DBSForeignKeyModifyRule rule, boolean mixWithBackground) {
        String colorId = rule == null ? null : DELETE_RULE_COLOR_IDS.get(rule);
        if (colorId == null) {
            return null;
        }
        var colorRegistry = UIUtils.getColorRegistry();
        Color color = colorRegistry.get(colorId);
        if (color == null || !mixWithBackground) {
            return color;
        }
        Color background = colorRegistry.get(ERDUIConstants.COLOR_ERD_ATTR_BACKGROUND);
        return UIUtils.getSharedColor(UIUtils.blend(background.getRGB(), color.getRGB(), 50));
    }
}
