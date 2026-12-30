"""Read-only fixtures, reachable only on the Compose network."""
import asyncio
from datetime import datetime, timezone
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import threading
from fixture_profile import BASELINE_W, METRIC, RECOVERED_W, SPIKE_W

from asyncua import Server, ua
from asyncua.common.callback import CallbackType
from pymodbus.datastore import ModbusSequentialDataBlock, ModbusServerContext, ModbusSlaveContext
from pymodbus.server import ModbusTcpServer

HOST = os.environ["HOST"]
BIND = "0.0.0.0"
HTTP_PORT = 8181
MODBUS_PORT = 1502
OPC_PORT = 4840
OPC_PATH = f"opc.tcp://{HOST}:{OPC_PORT}/checks/"
HTTP_ROOT = f"http://{HOST}:{HTTP_PORT}"
NODE = "ns=2;s=Power"
THRESHOLD_W = 1000
READ_HOLDING = 3
POLL_TIMEOUT_SECONDS = 2
STALL_SECONDS = POLL_TIMEOUT_SECONDS + 1
REGISTER = 0
UNIT_ID = 1
INVALID_REGISTER = 99
OPERATION_TIMEOUT_SECONDS = 30
MAX_WEBHOOK_BYTES = 1_048_576
MAX_CHUNK_LINE_BYTES = 1024
HEX_RADIX = 16
DATASTORE_BASE = 1
# Independent UINT32 wire captures with swapped bytes and low word first.
POWER_REGISTERS = {
    BASELINE_W: (0x2D01, 0x0100),
    RECOVERED_W: (0x9D01, 0x0100),
    SPIKE_W: (0x7D05, 0x0100),
}


def reading(value):
    return {"timestamp": datetime.now(timezone.utc).isoformat(), "metrics": {METRIC: value}}


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        if self.server.offline.is_set():
            threading.Event().wait(STALL_SECONDS)
            return
        body = json.dumps(self.server.sample).encode()
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(body)

    def read_payload(self):
        if self.headers.get("Transfer-Encoding", "").lower() != "chunked":
            size = int(self.headers["Content-Length"])
            if not 0 < size <= MAX_WEBHOOK_BYTES:
                raise ValueError("Unexpected webhook size")
            return self.rfile.read(size)
        body = bytearray()
        while True:
            line = self.rfile.readline(MAX_CHUNK_LINE_BYTES)
            size = int(line.partition(b";")[0], HEX_RADIX)
            if not size:
                return body
            if size < 0 or len(body) + size > MAX_WEBHOOK_BYTES:
                raise ValueError("Unexpected webhook chunk size")
            body.extend(self.rfile.read(size))
            if self.rfile.readline(MAX_CHUNK_LINE_BYTES) != b"\r\n":
                raise ValueError("Invalid chunk end")

    def do_POST(self):
        if self.path != "/delivery":
            self.send_error(HTTPStatus.NOT_FOUND)
            return
        self.server.receipts.append(json.loads(self.read_payload()))
        self.send_response(HTTPStatus.NO_CONTENT)
        self.end_headers()


class ReadOnlyRegisters(ModbusSlaveContext):
    def validate(self, fc_as_hex, address, count=1):
        if fc_as_hex != READ_HOLDING:
            self.unexpected_operation.set()
            return False
        if address == INVALID_REGISTER:
            self.invalid_read.set()
        return super().validate(fc_as_hex, address, count)


class Fixtures:
    def __init__(self):
        self.invalid_node = threading.Event()
        self.invalid_read = threading.Event()
        self.unexpected_operation = threading.Event()
        self.web = ThreadingHTTPServer((BIND, HTTP_PORT), Handler)
        self.web.offline = threading.Event()
        self.web.sample = reading(BASELINE_W)
        self.web.receipts = []
        threading.Thread(target=self.web.serve_forever, daemon=True).start()
        self.loop = asyncio.new_event_loop()
        threading.Thread(target=self.loop.run_forever, daemon=True).start()

    def run(self, work):
        return asyncio.run_coroutine_threadsafe(work, self.loop).result(timeout=OPERATION_TIMEOUT_SECONDS)

    async def start(self, value):
        self.registers = ReadOnlyRegisters(hr=ModbusSequentialDataBlock(DATASTORE_BASE, list(POWER_REGISTERS[value])))
        self.registers.invalid_read = self.invalid_read
        self.registers.unexpected_operation = self.unexpected_operation
        context = ModbusServerContext(slaves={UNIT_ID: self.registers}, single=False)
        self.modbus = ModbusTcpServer(context=context, address=(BIND, MODBUS_PORT))
        await self.modbus.serve_forever(background=True)
        self.opc = Server()
        await self.opc.init()
        self.opc.set_endpoint(OPC_PATH)
        self.opc.set_security_policy([ua.SecurityPolicyType.NoSecurity])
        await self.opc.register_namespace("urn:voltcanary:checks")
        self.node = await self.opc.nodes.objects.add_variable(ua.NodeId.from_string(NODE), "Power", float(value))
        self.opc.subscribe_server_callback(CallbackType.ItemSubscriptionCreated, self.on_items)
        await self.opc.start()
        self.web.sample = reading(value)
        self.web.offline.clear()

    def on_items(self, event, service):
        if any(result.StatusCode.is_bad() for result in event.response_params):
            self.invalid_node.set()

    async def stop(self):
        self.web.offline.set()
        await self.modbus.shutdown()
        await self.opc.stop()

    async def set_power(self, value):
        self.web.sample = reading(value)
        self.registers.setValues(READ_HOLDING, REGISTER, list(POWER_REGISTERS[value]))
        await self.node.write_value(float(value))
