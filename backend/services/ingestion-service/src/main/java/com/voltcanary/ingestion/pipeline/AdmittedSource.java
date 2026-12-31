package com.voltcanary.ingestion.pipeline;

import com.voltcanary.common.events.telemetry.ProcessingContext;
import com.voltcanary.common.events.telemetry.SourceBindingSchemaPin;
import com.voltcanary.ingestion.source.ResolvedSource;

/** The source of a reading with the schema and the processing revision that apply to it. */
record AdmittedSource(
    ResolvedSource source,
    SourceBindingSchemaPin schemaPin,
    ProcessingContext processing
) {}
