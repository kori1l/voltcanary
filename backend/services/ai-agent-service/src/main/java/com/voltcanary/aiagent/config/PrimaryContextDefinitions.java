package com.voltcanary.aiagent.config;

import com.voltcanary.aiagent.adapter.ScopedDomainContextLoaders;
import java.util.List;

/** The context loaders this installation offers to the skills, in catalogue order. */
record PrimaryContextDefinitions(List<ScopedDomainContextLoaders.Definition> values) {
    PrimaryContextDefinitions {
        values = List.copyOf(values);
    }
}
