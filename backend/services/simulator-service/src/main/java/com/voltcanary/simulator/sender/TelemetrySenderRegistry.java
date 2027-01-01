package com.voltcanary.simulator.sender;

import com.voltcanary.common.business.failure.ApplicationFailure;
import com.voltcanary.simulator.domain.SimulationFailure;
import com.voltcanary.simulator.domain.SimulationProtocol;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TelemetrySenderRegistry {

    private final List<TelemetrySender> senders;

    public TelemetrySender senderFor(SimulationProtocol protocol) {
        return senders
            .stream()
            .filter(sender -> sender.supports(protocol))
            .findFirst()
            .orElseThrow(() ->
                new ApplicationFailure(
                    SimulationFailure.PROTOCOL_UNSUPPORTED,
                    "Unsupported simulation protocol: " + protocol
                )
            );
    }
}
