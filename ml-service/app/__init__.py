import sys

REQUIRED_PYTHON = (3, 12)

if sys.version_info[:2] != REQUIRED_PYTHON:
    required = ".".join(map(str, REQUIRED_PYTHON))
    current = ".".join(map(str, sys.version_info[:3]))
    raise RuntimeError(
        f"The ML service needs Python {required}, but this is Python {current}. "
        f"Create the environment again with: py -{required} -m venv .venv"
    )
