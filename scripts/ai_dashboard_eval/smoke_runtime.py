"""Reusable fixture-server lifecycle; no container or provider side effects on import."""
from contextlib import contextmanager
from threading import Thread


@contextmanager
def running_provider(server):
    thread = Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield server
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)
        if thread.is_alive():
            raise RuntimeError("Fixture server did not stop")
