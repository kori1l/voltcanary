package com.voltcanary.dashboard.adapter;

import com.voltcanary.common.business.OperationalFact;
import com.voltcanary.dashboard.contract.ComparisonIntervalBasis;
import com.voltcanary.dashboard.contract.QueryTypes.Frame;
import com.voltcanary.dashboard.contract.QueryTypes.IncidentMode;
import com.voltcanary.dashboard.port.DashboardEvidenceReads.ReadRequest;
import java.time.Instant;
import java.util.List;

/** Requests for the energy of a part of the original period. */
final class EnergyIntervals {

    private EnergyIntervals() {}

    static ReadRequest of(ReadRequest request, Instant from, Instant to) {
        return new ReadRequest(
            request.deviceIds(),
            request.accountId(),
            new Frame(
                from,
                to,
                request.time().asOf(),
                request.time().timezone(),
                true,
                null,
                null,
                ComparisonIntervalBasis.NONE
            ),
            request.metrics(),
            request.detailDeviceIds(),
            request.rows(),
            request.offset(),
            request.incidentMode(),
            request.series(),
            request.independentMetersConfirmed(),
            request.workspaceId()
        );
    }

    /** Energy of one device that is the only meter of its own cycle. */
    static ReadRequest ofDevice(ReadRequest request, OperationalFact fact) {
        var scoped = of(request, fact.startAt(), fact.endAt());
        return new ReadRequest(
            List.of(fact.deviceId()),
            scoped.accountId(),
            scoped.time(),
            scoped.metrics(),
            List.of(),
            scoped.rows(),
            0,
            IncidentMode.ACTIVE,
            List.of(),
            true,
            scoped.workspaceId()
        );
    }
}
