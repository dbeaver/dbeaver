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
package org.jkiss.dbeaver.model.ai.engine.copilot;

import org.jkiss.dbeaver.model.ai.engine.AIModel;
import org.jkiss.dbeaver.model.ai.engine.AIModelCatalog;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.util.List;

class CopilotModelCatalogTest extends DBeaverUnitTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void suggestsCopilotModelsWithoutCredentials(boolean global) throws Exception {
        CopilotProperties properties = new CopilotProperties();
        properties.setGlobal(global);
        Assertions.assertNull(properties.getToken());
        String providerId = properties.getProfileModelCatalogProviderId();
        Assertions.assertEquals("github-copilot", providerId);

        AIModelCatalog catalog = new AIModelCatalog(null, Clock.systemUTC(), monitor -> """
            {"api":{
              "github-copilot":{"models":{"copilot-model":{"modalities":{"input":["text"],"output":["text"]}}}},
              "openai":{"models":{"openai-model":{"modalities":{"input":["text"],"output":["text"]}}}}
            }}
            """);
        List<AIModel> models = catalog.getProfileModels(new VoidProgressMonitor(), providerId, false);
        Assertions.assertEquals(List.of("copilot-model"), models.stream().map(AIModel::name).toList());
    }
}
