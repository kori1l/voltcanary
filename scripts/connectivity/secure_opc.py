"""Run Milo against a loopback-only OPC UA server with disposable identities."""
import asyncio
from datetime import datetime, timedelta, timezone
from enum import Enum
from ipaddress import ip_address
import os
from pathlib import Path
import secrets
import shutil
import socket
from tempfile import TemporaryDirectory

from asyncua import Server, ua
from asyncua.server.user_managers import CertificateUserManager, User, UserRole
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

ROOT = Path(__file__).resolve().parents[2]
HOST = "127.0.0.1"
RSA_BITS = 2048
PUBLIC_EXPONENT = 65537
CERT_WINDOW = timedelta(days=1)
SECRET_BYTES = 24
POWER_W = 301.0
NAMESPACE = "urn:vc:meter"


class Identity(str, Enum):
    SERVER = "server"
    APPLICATION = "application"
    USER = "user"
    REPLACEMENT = "replacement"
    EXPIRED = "expired"

    @property
    def uri(self):
        return f"urn:vc:fixture:{self.value}"


def issue(directory, identity):
    key = rsa.generate_private_key(public_exponent=PUBLIC_EXPONENT, key_size=RSA_BITS)
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, identity.value)])
    now = datetime.now(timezone.utc)
    end = now - CERT_WINDOW if identity == Identity.EXPIRED else now + CERT_WINDOW
    cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
            .public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(end - CERT_WINDOW - CERT_WINDOW).not_valid_after(end)
            .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
            .add_extension(x509.KeyUsage(digital_signature=True, content_commitment=True,
                                        key_encipherment=True, data_encipherment=True,
                                        key_agreement=False, key_cert_sign=True, crl_sign=False,
                                        encipher_only=False, decipher_only=False), critical=True)
            .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH,
                                                 ExtendedKeyUsageOID.CLIENT_AUTH]), critical=False)
            .add_extension(x509.SubjectAlternativeName([x509.UniformResourceIdentifier(identity.uri),
                                                       x509.DNSName("localhost"),
                                                       x509.DNSName(socket.gethostname()),
                                                       x509.IPAddress(ip_address(HOST))]), critical=False)
            .add_extension(x509.SubjectKeyIdentifier.from_public_key(key.public_key()), critical=False)
            .add_extension(x509.AuthorityKeyIdentifier.from_issuer_public_key(key.public_key()), critical=False)
            .sign(key, hashes.SHA256()))
    (directory / f"{identity.value}.pem").write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    (directory / f"{identity.value}.key.pem").write_bytes(key.private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))


class Users(CertificateUserManager):
    def __init__(self, password):
        super().__init__()
        self.password = password

    def get_user(self, iserver, username=None, password=None, certificate=None):
        if username is not None:
            if username == "meter" and password == self.password:
                return User(role=UserRole.User, name=username)
            return None
        return super().get_user(iserver, certificate=certificate)


async def run(directory):
    for identity in Identity:
        issue(directory, identity)
    password = secrets.token_hex(SECRET_BYTES)
    users = Users(password)
    for identity in (Identity.USER, Identity.REPLACEMENT):
        await users.add_user(directory / f"{identity.value}.pem", identity.value)
    server = Server(user_manager=users)
    await server.init()
    application = x509.load_pem_x509_certificate((directory / "application.pem").read_bytes())

    async def check_client(certificate, description):
        if certificate != application or description.ApplicationUri != Identity.APPLICATION.uri:
            raise ua.UaStatusCodeError(ua.StatusCodes.BadCertificateUntrusted)

    server.set_certificate_validator(check_client)
    with socket.socket() as probe:
        probe.bind((HOST, 0))
        endpoint = f"opc.tcp://{HOST}:{probe.getsockname()[1]}/secure/"
    server.set_endpoint(endpoint)
    await server.set_application_uri(Identity.SERVER.uri)
    await server.load_certificate(directory / "server.pem")
    await server.load_private_key(directory / "server.key.pem")
    server.set_security_policy([ua.SecurityPolicyType.Basic256Sha256_SignAndEncrypt,
                                ua.SecurityPolicyType.Basic256Sha256_Sign])
    server.set_security_IDs(["Basic256Sha256", "Username"])
    index = await server.register_namespace(NAMESPACE)
    await server.nodes.objects.add_variable(index, "Power", POWER_W)
    async with server:
        process = await asyncio.create_subprocess_exec(
            shutil.which("mvn.cmd" if os.name == "nt" else "mvn"), "-pl", "services/ingestion-service",
            "-am", "-Dtest=SecureOpcUaIT", "-Dsurefire.failIfNoSpecifiedTests=false", "test",
            cwd=ROOT / "backend", env=dict(os.environ, VC_OPC_DIR=str(directory),
                                          VC_OPC_URL=endpoint, VC_OPC_PASSWORD=password))
        return await process.wait()


if __name__ == "__main__":
    with TemporaryDirectory() as temp:
        raise SystemExit(asyncio.run(run(Path(temp))))
