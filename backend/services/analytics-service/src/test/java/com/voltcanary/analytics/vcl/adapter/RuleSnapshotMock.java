package com.voltcanary.analytics.vcl.adapter;

import static org.mockito.Mockito.doReturn;

/** A mocked compilation snapshot whose preparations are written to the transcript under one name. */
record RuleSnapshotMock(
    RuleCompilationSnapshot snapshot,
    RuleWindowPreparation windows,
    RuleIntervalPreparation intervals,
    IntervalWindowStaging staging,
    RuleSessionPreparation sessions,
    RuleSustainedPreparation sustained
) {
    private static final String NAME = "snapshot";

    static RuleSnapshotMock in(CallTranscript transcript) {
        var mock = new RuleSnapshotMock(
            transcript.collaborator(RuleCompilationSnapshot.class, NAME),
            transcript.collaborator(RuleWindowPreparation.class, NAME),
            transcript.collaborator(RuleIntervalPreparation.class, NAME),
            transcript.collaborator(IntervalWindowStaging.class, NAME),
            transcript.collaborator(RuleSessionPreparation.class, NAME),
            transcript.collaborator(RuleSustainedPreparation.class, NAME)
        );
        doReturn(mock.windows).when(mock.snapshot).windows();
        doReturn(mock.intervals).when(mock.snapshot).intervals();
        doReturn(mock.staging).when(mock.snapshot).staging();
        doReturn(mock.sessions).when(mock.snapshot).sessions();
        doReturn(mock.sustained).when(mock.snapshot).sustained();
        return mock;
    }

    /** Asking the snapshot for a preparation reads nothing, so the transcript leaves it out. */
    static boolean isPreparation(Class<?> type) {
        return (
            type == RuleWindowPreparation.class ||
            type == RuleIntervalPreparation.class ||
            type == IntervalWindowStaging.class ||
            type == RuleSessionPreparation.class ||
            type == RuleSustainedPreparation.class
        );
    }
}
