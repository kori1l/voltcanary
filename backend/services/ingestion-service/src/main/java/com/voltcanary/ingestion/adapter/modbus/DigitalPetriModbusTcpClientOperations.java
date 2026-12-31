package com.voltcanary.ingestion.adapter.modbus;

import com.digitalpetri.modbus.client.ModbusTcpClient;
import com.digitalpetri.modbus.exceptions.ModbusResponseException;
import com.digitalpetri.modbus.exceptions.ModbusTimeoutException;
import com.digitalpetri.modbus.pdu.ReadHoldingRegistersRequest;
import com.digitalpetri.modbus.pdu.ReadInputRegistersRequest;
import com.digitalpetri.modbus.tcp.client.NettyTcpClientTransport;
import com.voltcanary.ingestion.adapter.api.AdapterFailure;
import com.voltcanary.ingestion.adapter.api.ConnectorAddressPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Component;

@Component
class DigitalPetriModbusTcpClientOperations implements ModbusTcpClientOperations {

    private final ConnectorAddressPolicy addresses;

    DigitalPetriModbusTcpClientOperations(ConnectorAddressPolicy addresses) {
        this.addresses = addresses;
    }

    @Override
    public List<ModbusReadResult> read(ModbusTcpAdapterConfig config) {
        long deadline = System.nanoTime() + config.timeout().toNanos();
        addresses.require(config.host());
        NettyTcpClientTransport transport = NettyTcpClientTransport.create(builder ->
            builder
                .setHostname(config.host())
                .setPort(config.port())
                .setConnectTimeout(config.timeout())
        );
        ModbusTcpClient client = ModbusTcpClient.create(transport, builder ->
            builder.setRequestTimeout(config.timeout())
        );
        try {
            await(client.connectAsync(), deadline);
            List<ModbusReadResult> results = new ArrayList<>();
            for (ModbusReadRequest request : config.readRequests()) {
                remaining(deadline);
                results.add(read(client, config.unitId(), request, deadline));
            }
            remaining(deadline);
            return List.copyOf(results);
        } catch (TimeoutException exception) {
            throw new AdapterFailure(AdapterFailure.Code.TIMEOUT, exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AdapterFailure(AdapterFailure.Code.OPERATION_FAILED, exception);
        } catch (ExecutionException exception) {
            var code = switch (exception.getCause()) {
                case ModbusTimeoutException timeout -> AdapterFailure.Code.TIMEOUT;
                case ModbusResponseException rejected -> AdapterFailure.Code.ENDPOINT_REJECTED;
                default -> AdapterFailure.Code.OPERATION_FAILED;
            };
            throw new AdapterFailure(code, exception);
        } finally {
            client.disconnectAsync();
        }
    }

    private static long remaining(long deadline) throws TimeoutException {
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) {
            throw new TimeoutException();
        }
        return nanos;
    }

    private static <T> T await(CompletionStage<T> operation, long deadline)
        throws InterruptedException, ExecutionException, TimeoutException
    {
        return operation.toCompletableFuture().get(remaining(deadline), TimeUnit.NANOSECONDS);
    }

    private ModbusReadResult read(
        ModbusTcpClient client,
        int unitId,
        ModbusReadRequest request,
        long deadline
    ) throws InterruptedException, ExecutionException, TimeoutException {
        int[] registers = switch (request.function()) {
            case HOLDING_REGISTER -> toRegisters(
                await(
                    client.readHoldingRegistersAsync(
                        unitId,
                        new ReadHoldingRegistersRequest(request.address(), request.quantity())
                    ),
                    deadline
                ).registers()
            );
            case INPUT_REGISTER -> toRegisters(
                await(
                    client.readInputRegistersAsync(
                        unitId,
                        new ReadInputRegistersRequest(request.address(), request.quantity())
                    ),
                    deadline
                ).registers()
            );
        };
        return new ModbusReadResult(request, registers);
    }

    private int[] toRegisters(byte[] bytes) {
        if (bytes.length % 2 != 0) {
            throw new IllegalStateException("Modbus TCP register response has an odd byte count");
        }
        int[] registers = new int[bytes.length / 2];
        for (int index = 0; index < registers.length; index++) {
            registers[index] =
                (Byte.toUnsignedInt(bytes[index * 2]) << 8) |
                Byte.toUnsignedInt(bytes[index * 2 + 1]);
        }
        return registers;
    }
}
