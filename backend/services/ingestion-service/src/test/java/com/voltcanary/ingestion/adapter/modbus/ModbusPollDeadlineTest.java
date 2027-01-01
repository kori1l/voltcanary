package com.voltcanary.ingestion.adapter.modbus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.voltcanary.common.business.source.ModbusByteOrder;
import com.voltcanary.common.business.source.ModbusDataType;
import com.voltcanary.common.business.source.ModbusRegisterFunction;
import com.voltcanary.common.business.source.ModbusTimestampPolicy;
import com.voltcanary.common.business.source.ModbusWordOrder;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class ModbusPollDeadlineTest {

    private static final Duration POLL_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration FIRST_DELAY = Duration.ofMillis(1200);
    private static final Duration CLEANUP_MARGIN = Duration.ofMillis(550);
    private static final int TEST_TIMEOUT_SECONDS = 12;
    private static final int CLIENT_QUEUE = 2;
    private static final int DYNAMIC_PORT = 0;
    private static final int REQUEST_BYTES = 12;

    @Test
    @Timeout(TEST_TIMEOUT_SECONDS)
    void slowGroupExhaustsOneBudgetAndClosesWithoutBlockingSibling() throws Exception {
        try (
            var pool = Executors.newVirtualThreadPerTaskExecutor();
            var slow = listener();
            var healthy = listener()
        ) {
            var firstRead = new CountDownLatch(1);
            var secondRead = new CountDownLatch(1);
            var stalled = pool.submit(() -> {
                try (var socket = slow.accept()) {
                    socket.setSoTimeout((int) POLL_TIMEOUT.toMillis());
                    var input = new DataInputStream(socket.getInputStream());
                    byte[] request = input.readNBytes(REQUEST_BYTES);
                    firstRead.countDown();
                    Thread.sleep(FIRST_DELAY);
                    reply(request, new DataOutputStream(socket.getOutputStream()));
                    assertThat(input.readNBytes(REQUEST_BYTES)).hasSize(REQUEST_BYTES);
                    secondRead.countDown();
                    return input.read();
                }
            });
            Callable<Boolean> serveHealthy = () -> {
                try (var socket = healthy.accept()) {
                    var request = socket.getInputStream().readNBytes(REQUEST_BYTES);
                    reply(request, new DataOutputStream(socket.getOutputStream()));
                    return true;
                }
            };
            var client = new DigitalPetriModbusTcpClientOperations(host -> {});
            // Initialize Netty and its codecs before measuring the two-read wire deadline.
            var warmup = pool.submit(serveHealthy);
            assertThat(client.read(config(healthy, false)).getFirst().registers()).containsExactly(
                301
            );
            assertThat(warmup.get()).isTrue();
            var sibling = pool.submit(serveHealthy);
            long started = System.nanoTime();
            var group = pool.submit(() -> client.read(config(slow, true)));
            assertThat(firstRead.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
            assertThat(client.read(config(healthy, false)).getFirst().registers()).containsExactly(
                301
            );
            assertThat(sibling.get()).isTrue();
            assertThat(group.isDone()).isFalse();
            assertThatThrownBy(group::get)
                .isInstanceOf(ExecutionException.class)
                .cause()
                .isInstanceOfSatisfying(AdapterFailure.class, failure ->
                    assertThat(AdapterFailure.classify(failure)).isEqualTo(
                        AdapterFailure.Code.TIMEOUT
                    )
                );
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(
                POLL_TIMEOUT.plus(CLEANUP_MARGIN)
            );
            assertThat(stalled.get()).isEqualTo(-1);
            assertThat(secondRead.getCount()).isZero();
        }
    }

    private static ServerSocket listener() throws Exception {
        var server = new ServerSocket(DYNAMIC_PORT, CLIENT_QUEUE, InetAddress.getLoopbackAddress());
        server.setSoTimeout((int) POLL_TIMEOUT.plus(FIRST_DELAY).toMillis());
        return server;
    }

    private static void reply(byte[] request, DataOutputStream output) throws Exception {
        assertThat(request).hasSize(REQUEST_BYTES);
        output.write(new byte[] { request[0], request[1], 0, 0, 0, 5, 1, 3, 2, 1, 45 });
        output.flush();
    }

    private static ModbusTcpAdapterConfig config(ServerSocket server, boolean grouped) {
        var first = register("power", 0);
        var registers = grouped ? List.of(first, register("voltage", 1)) : List.of(first);
        return new ModbusTcpAdapterConfig(
            server.getInetAddress().getHostAddress(),
            server.getLocalPort(),
            1,
            POLL_TIMEOUT,
            POLL_TIMEOUT,
            ModbusTimestampPolicy.POLL_TIME,
            registers
        );
    }

    private static ModbusRegisterMapping register(String metric, int address) {
        return new ModbusRegisterMapping(
            metric,
            ModbusRegisterFunction.HOLDING_REGISTER,
            address,
            ModbusDataType.UINT16,
            1,
            0,
            null,
            ModbusByteOrder.BIG_ENDIAN,
            ModbusWordOrder.BIG_ENDIAN
        );
    }
}
