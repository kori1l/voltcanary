"""Optional, isolated Chrome proof of the current device telemetry page."""
import os
from urllib.parse import quote, urlencode
from datetime import datetime, timedelta
from playwright.sync_api import sync_playwright
from fixture_profile import METRIC, Protocol

CONSOLE = "http://localhost:3000"
PAGE_TIMEOUT_MS = 45_000
CHART = ".annotated-chart svg[role=img] :is(polyline, .telemetry-envelope-line)"
RANGE_BEFORE = timedelta(minutes=4)
RANGE_AFTER = timedelta(minutes=1)
MIN_DISTINCT_LEVELS = 3


def verify_charts(accounts, results):
    with sync_playwright() as runtime:
        # Keep the console origin and CORS checks intact on isolated gateway builds.
        gateway = os.environ.get("CONNECTIVITY_GATEWAY")
        args = []
        if gateway:
            from urllib.parse import urlsplit
            target = urlsplit(gateway)
            if target.hostname != "127.0.0.1" or not target.port:
                raise ValueError("Expected a local gateway port")
            args.append(f"--host-resolver-rules=MAP localhost:8080 127.0.0.1:{target.port}")
        browser = runtime.chromium.launch(channel="chrome", headless=True, args=args)
        try:
            for mode in Protocol:
                actor = accounts[mode]
                device = results[mode]["device"]
                latest = datetime.fromisoformat(results[mode]["latest"].replace("Z", "+00:00"))
                query = urlencode({"tab": "telemetry", "metric": METRIC,
                                   "from": (latest - RANGE_BEFORE).isoformat(),
                                   "to": (latest + RANGE_AFTER).isoformat()})
                target = f"/devices/{device}?{query}"
                context = browser.new_context()
                try:
                    page = context.new_page()
                    page.set_default_timeout(PAGE_TIMEOUT_MS)
                    page.goto(f"{CONSOLE}/login?returnTo={quote(target, safe='')}")
                    page.locator('input[type="email"]').fill(actor["email"])
                    page.locator('input[type="password"]').fill(actor["password"])
                    page.locator('button[type="submit"]').click()
                    page.wait_for_url(f"**/devices/{device}**")
                    page.locator(CHART).first.wait_for(state="attached")
                    series = page.locator(CHART).evaluate_all(
                        """lines => lines.flatMap(line => line.points ? Array.from(line.points, point => point.y)
                        : [line.y1.baseVal.value, line.y2.baseVal.value])""")
                    if len(set(series)) < MIN_DISTINCT_LEVELS:
                        raise AssertionError(f"Expected three distinct chart levels for {mode}")
                    print("PASS", mode, "rendered chart", flush=True)
                finally:
                    context.close()
        finally:
            browser.close()
