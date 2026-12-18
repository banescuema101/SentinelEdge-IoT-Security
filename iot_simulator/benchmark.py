import json
import time
import requests
from concurrent.futures import ThreadPoolExecutor

URL = "http://localhost:8085/api/telemetry"
TOTAL_REQUESTS = 100
WORKERS = 10

# Load valid API keys automatically from edge-gateways.json
with open("edge-gateways.json", "r", encoding="utf-8") as f:
    gateways = json.load(f)

api_keys = [gw["api_key"] for gw in gateways if gw.get("api_key")]
if not api_keys:
    raise RuntimeError("No API keys found in edge-gateways.json!")

PAYLOAD = {
    "sourceIp": "192.168.1.50",
    "targetPort": 443,
    "attackType": "BENIGN",
    "severity": "LOW",
    "confidence": 0.12,
    "packetRate": 120.0
}

session = requests.Session()

def send_request(i):
    headers = {"X-API-KEY": api_keys[i % len(api_keys)]}
    t0 = time.perf_counter()
    resp = session.post(URL, json=PAYLOAD, headers=headers)
    elapsed_ms = (time.perf_counter() - t0) * 1000
    return elapsed_ms, resp.status_code

if __name__ == "__main__":
    print(f"Starting benchmark: {TOTAL_REQUESTS} requests across {len(api_keys)} gateways...")
    start_time = time.perf_counter()

    with ThreadPoolExecutor(max_workers=WORKERS) as executor:
        results = list(executor.map(send_request, range(TOTAL_REQUESTS)))

    total_duration = time.perf_counter() - start_time
    ok_latencies = [lat for lat, code in results if code == 200]
    rate_limited = sum(1 for _, code in results if code == 429)

    print(f"Succeeded (200 OK): {len(ok_latencies)}/{TOTAL_REQUESTS}")
    if rate_limited:
        print(f"Rate-limited (429): {rate_limited} (increase the policy limit to test higher concurrency)")
    if ok_latencies:
        print(f"Throughput: {len(ok_latencies) / total_duration:.1f} req/sec")
        print(f"Average latency: {sum(ok_latencies) / len(ok_latencies):.1f} ms")