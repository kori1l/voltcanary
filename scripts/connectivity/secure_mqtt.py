"""Run two isolated TLS Mosquitto brokers and a deterministic SUBACK refusal."""
import asyncio
from contextlib import ExitStack
from datetime import datetime, timedelta, timezone
from enum import Enum
from ipaddress import ip_address
import os
from pathlib import Path
import shutil
import socket
import subprocess
from tempfile import TemporaryDirectory

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

ROOT = Path(__file__).resolve().parents[2]
HOST = "127.0.0.1"
PORT = 8883
IMAGE = "eclipse-mosquitto:2.0.22"
RSA_BITS = 2048
EXPONENT = 65537
VALIDITY = timedelta(days=1)
PACKET_TIMEOUT_SECONDS = 10
MAX_SINGLE_BYTE_LENGTH = 127
CONNACK = bytes.fromhex("20 02 00 00")
SUBACK = bytes.fromhex("90 03")
REFUSAL = bytes.fromhex("80")
PACKET_ID_BYTES = 2
CONTROL_POLL_SECONDS = 0.1


class Broker(str, Enum):
    EAST = "east"
    WEST = "west"


def name(value):
    return x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, value)])


def certificates(directory, broker):
    now = datetime.now(timezone.utc)
    ca = rsa.generate_private_key(public_exponent=EXPONENT, key_size=RSA_BITS)
    issuer = name(f"{broker.value}-ca")
    base = x509.CertificateBuilder().issuer_name(issuer).not_valid_before(now - VALIDITY).not_valid_after(now + VALIDITY)
    root = (base.subject_name(issuer).serial_number(x509.random_serial_number()).public_key(ca.public_key())
            .add_extension(x509.BasicConstraints(ca=True, path_length=0), critical=True).sign(ca, hashes.SHA256()))
    directory.mkdir()
    mounted = directory / "broker"
    mounted.mkdir()
    (mounted / "ca.pem").write_bytes(root.public_bytes(serialization.Encoding.PEM))
    for target, usage in ((mounted, ExtendedKeyUsageOID.SERVER_AUTH), (directory, ExtendedKeyUsageOID.CLIENT_AUTH)):
        key = rsa.generate_private_key(public_exponent=EXPONENT, key_size=RSA_BITS)
        cert = (base.subject_name(name(target.name)).serial_number(x509.random_serial_number())
                .public_key(key.public_key())
                .add_extension(x509.ExtendedKeyUsage([usage]), critical=False)
                .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ip_address(HOST))]), critical=False)
                .sign(ca, hashes.SHA256()))
        (target / "cert.pem").write_bytes(cert.public_bytes(serialization.Encoding.PEM))
        (target / "key.pem").write_bytes(key.private_bytes(serialization.Encoding.PEM,
            serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
    (mounted / "mosquitto.conf").write_text(
        f"listener {PORT}\ncafile /fixture/ca.pem\ncertfile /fixture/cert.pem\nkeyfile /fixture/key.pem\n"
        "require_certificate true\nuse_identity_as_username true\nallow_anonymous false\n"
        "persistence false\n")
    return mounted


def docker(*args):
    return subprocess.check_output(["docker", *args], text=True).strip()


async def packet(reader):
    header = await reader.readexactly(PACKET_ID_BYTES)
    if header[1] > MAX_SINGLE_BYTE_LENGTH:
        raise ValueError("Unexpected fixture packet length")
    return await reader.readexactly(header[1])


async def deny(reader, writer):
    try:
        await asyncio.wait_for(packet(reader), PACKET_TIMEOUT_SECONDS)
        writer.write(CONNACK)
        await writer.drain()
        request = await asyncio.wait_for(packet(reader), PACKET_TIMEOUT_SECONDS)
        writer.write(SUBACK + request[:PACKET_ID_BYTES] + REFUSAL)
        await writer.drain()
        await reader.read()
    finally:
        writer.close()


async def run():
    with TemporaryDirectory() as temp, ExitStack() as stack:
        env = dict(os.environ, VC_MQTT_DIR=temp)
        for broker in Broker:
            mounted = certificates(Path(temp) / broker.value, broker)
            with socket.socket() as probe:
                probe.bind((HOST, 0))
                host_port = probe.getsockname()[1]
            container = docker("run", "-d", "-p", f"{HOST}:{host_port}:{PORT}", "-v", f"{mounted}:/fixture:ro",
                               IMAGE, "mosquitto", "-c", "/fixture/mosquitto.conf")
            stack.callback(docker, "rm", "-f", container)
            env[f"VC_MQTT_{broker.name}"] = "ssl://" + docker("port", container, str(PORT))
            if broker == Broker.EAST:
                east = container
        async with await asyncio.start_server(deny, HOST, 0) as refusal:
            env["VC_MQTT_DENIED"] = f"tcp://{HOST}:{refusal.sockets[0].getsockname()[1]}"
            process = await asyncio.create_subprocess_exec(
                shutil.which("mvn.cmd" if os.name == "nt" else "mvn"), "-pl", "services/ingestion-service",
                "-am", "-Dtest=SecureMqttIT", "-Dsurefire.failIfNoSpecifiedTests=false", "test",
                cwd=ROOT / "backend", env=env)
            request = Path(temp) / "restart-east"
            while process.returncode is None and not request.exists():
                await asyncio.sleep(CONTROL_POLL_SECONDS)
            if request.exists():
                await asyncio.to_thread(docker, "restart", east)
                if "ssl://" + docker("port", east, str(PORT)) != env["VC_MQTT_EAST"]:
                    raise RuntimeError("MQTT listener changed after restart")
                (Path(temp) / "restarted-east").touch()
            return await process.wait()


if __name__ == "__main__":
    import sys
    from pathlib import Path
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    from docker_lease import lease
    with lease("secure_mqtt"):
        raise SystemExit(asyncio.run(run()))
