import json
import random
import threading
import time
from concurrent.futures import ThreadPoolExecutor
import requests

# initial folosisem localhost.., dar incerca
# sa fac o translatarea mai intai in ipv6 si docker swarm e doar
# pe ipv4
BASE_URL = "http://127.0.0.1:8085/api"


# trimit un request GET catre /api/devices/sync-policy
# cu header-ul X-API-KEY al gateway-ului (vezi edge-gatewawys.json)

def sync_policy(gateway):
    headers = {"X-API-KEY": gateway["api_key"]}
    try:
        resp = requests.get(f"{BASE_URL}/devices/sync-policy", headers=headers, timeout=5)
        print(f"[{gateway['name']}] SYNC POLICY -> {resp.status_code}: {resp.json()}")
        if resp.status_code == 200:
            return resp.json()
        else:
            return None

    except Exception as e:
        print(f"[{gateway['name']}] SYNC ERROR: {e}")
        return None


def send_telemetry(gateway, payload):
    headers = {
        "X-API-KEY": gateway["api_key"],
        "Content-Type": "application/json"
    }
    try:
        resp = requests.post(f"{BASE_URL}/telemetry", headers=headers, json=payload, timeout=5)
        body = resp.json() if resp.content else {}
        print(f"[{gateway['name']}] TELEMETRY ({payload['attackType']}/{payload['severity']}) -> {resp.status_code}: {body}")
        return resp.status_code
    except Exception as e:
        print(f"[{gateway['name']}] REQUEST ERROR: {e}")
        return None


# cum se comporta device-ul legitim:
def run_normal_gateway(gateway):
    sync_policy(gateway)
    for _ in range(8):
        payload = {
            "attackType": "NORMAL",
            "severity": "LOW",
            "sourceIp": f"10.0.1.{random.randint(10, 99)}",
            "targetPort": 443,
            # rata de pachete intre 50 si 180 pps, confidence intre 0.02 si 0.25
            "packetRate": round(random.uniform(50.0, 180.0), 2),
            "confidence": round(random.uniform(0.02, 0.25), 2)
        }
        send_telemetry(gateway, payload)
        time.sleep(2)

# sincronizeaza politica, citeste durata carantinei
# aici folosesc un ThreadPoolExecutor(max_workers=4), pt a lansa
# 4 cereri simultan cu acelasi atac. SYN_FLOOD (MEDIUM, confidence: 0.91)
# cu asta, testez lock-ul distribuit din Redis (acquireLockWithRetry):
#
# fara lock, cele 4 thread-uri
# ar suprascrie simultan contorul consecutiveAttacks. Cu lock, ele sunt procesate
# pe rand (1/3, 2/3, iar al 3-lea declanseaza AUTO_QUARANTINED pentru 60 de secunde.
# iar al patrulea primeste 403...

# apoi mai astept 1 secunda si mai trimit o cerere SYN_Flood pentru a confirma ca device-ul primeste 403 forbidden
# atata timp cat cheia exista in redis

# thread-ul acum sta in sleep 62 secunde (p.cand expira ttl-ul din redis), apoi trimite un pachet
# NORMAL. Backend-ul detecteaza expirarea ttl-ului si il trece singur din AUTO_QUARANTINED inapoi in ACTIVE.


def run_burst_attacker(gateway):
    policy = sync_policy(gateway)
    quarantine_ttl = policy.get("quarantineDurationSeconds", 60) if policy else 60

    print(f"[{gateway['name']}] Incepe runda concurenta de atacuri...")
    attack_payload = {
        "attackType": "SYN_Flood",
        "severity": "MEDIUM",
        "sourceIp": "192.168.50.77",
        "targetPort": 8080,
        "packetRate": 4500.0,
        "confidence": 0.91
    }
    with ThreadPoolExecutor(max_workers=4) as pool:
        for _ in range(4):
            pool.submit(send_telemetry, gateway, attack_payload)

    time.sleep(1)
    # Incercam sa trimitem in timpul carantinei -> trebuie sa primim 403 Forbidden
    send_telemetry(gateway, attack_payload)

    # Asteptam expirarea TTL-ului din Redis pentru a demonstra auto-vindecarea
    print(f"[{gateway['name']}] Astept {quarantine_ttl + 2}s expirarea carantinei din Redis. (avem un sleep(62)")
    time.sleep(quarantine_ttl + 2)

    normal_payload = {
        "attackType": "NORMAL",
        "severity": "LOW",
        "sourceIp": "10.0.2.15",
        "targetPort": 443,
        "packetRate": 95.0,
        "confidence": 0.08
    }
    send_telemetry(gateway, normal_payload)


def run_critical_attacker(gateway):
    time.sleep(3)
    sync_policy(gateway)
    critical_payload = {
        "attackType": "Ransomware_C2",
        "severity": "CRITICAL",
        "sourceIp": "185.220.101.4",
        "targetPort": 445,
        "packetRate": 9800.0,
        "confidence": 0.99
    }
    send_telemetry(gateway, critical_payload)
    time.sleep(1)
    # orice cerere ulterioara va primi 403 (BANNED)
    send_telemetry(gateway, critical_payload)


def main():
    with open("edge-gateways.json", "r", encoding="utf-8") as f:
        gateways = json.load(f)

    # lista de thread-uri: (initial empty)
    threads = []
    for gw in gateways:
        profile = gw.get("profile", "NORMAL").upper()
        if profile == "ATTACK_BURST":
            target = run_burst_attacker
        elif profile == "CRITICAL":
            target = run_critical_attacker
        else:
            target = run_normal_gateway

        t = threading.Thread(target=target, args=(gw,), daemon=True)
        threads.append(t)
        t.start()

    for t in threads:
        t.join()

    print("\nsimulare incheiata")


if __name__ == "__main__":
    main()