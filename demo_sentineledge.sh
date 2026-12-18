#!/usr/bin/env bash
set -e

KC_URL="http://localhost:8180/realms/sentineledge/protocol/openid-connect/token"
MGMT_URL="http://localhost:8081"
TELEM_URL="http://localhost:8085"

# Extrage automat clientId si secret din realm-export.json
read -r CLIENT_ID CLIENT_SECRET < <(python3 -c '
import json
with open("realm-export.json", encoding="utf-8") as f:
    data = json.load(f)
for c in data.get("clients", []):
    if c.get("secret") and not c.get("clientId", "").startswith("realm-"):
        print(c["clientId"], c["secret"])
        break
')

VIEWER_USER="viewer"
VIEWER_PASS="viewer"
ADMIN_USER="admin_platform"
ADMIN_PASS="admin"

RUN_ID=$(date +%s)

json_val() {
  echo "$1" | python3 -c "import sys, json; data=json.load(sys.stdin); print(data.get('$2', ''))"
}

get_token() {
  local user="$1"
  local pass="$2"
  local resp
  resp=$(curl -s -X POST "$KC_URL" \
    -H "Content-Type: application/x-www-form-urlencoded" \
    -d "grant_type=password" \
    -d "client_id=$CLIENT_ID" \
    -d "client_secret=$CLIENT_SECRET" \
    -d "username=$user" \
    -d "password=$pass")
  local tok
  tok=$(json_val "$resp" "access_token")
  if [ -z "$tok" ]; then
    echo "EROARE Keycloak pentru user '$user' (client=$CLIENT_ID): $resp" >&2
    exit 1
  fi
  echo "$tok"
}

echo "--- [1/12] Obținere token-uri JWT din Keycloak (client: $CLIENT_ID) ---"
TOKEN_VIEWER=$(get_token "$VIEWER_USER" "$VIEWER_PASS")
TOKEN_ADMIN=$(get_token "$ADMIN_USER" "$ADMIN_PASS")
echo "Token VIEWER OK: ${TOKEN_VIEWER:0:25}..."
echo "Token ADMIN  OK: ${TOKEN_ADMIN:0:25}..."

echo -e "\n--- [2/12] Sincronizare utilizatori & verificare RBAC ---"
curl -s -X POST "$MGMT_URL/api/users/sync" -H "Authorization: Bearer $TOKEN_VIEWER"
echo ""
HTTP_RBAC=$(curl -s -o /dev/null -w "%{http_code}" -X GET "$MGMT_URL/api/admin/companies" \
  -H "Authorization: Bearer $TOKEN_VIEWER")
echo "Status VIEWER pe /api/admin/companies (așteptat 403): $HTTP_RBAC"

echo -e "\n--- [3/12] Înrolare companie nouă (Colecția B) ---"
ENROLL_RESP=$(curl -s -X POST "$MGMT_URL/api/companies/enroll" \
  -H "Authorization: Bearer $TOKEN_VIEWER" \
  -H "Content-Type: application/json" \
  -d "{
    \"name\": \"Demo Edge SRL $RUN_ID\",
    \"cui\": \"RO$RUN_ID\",
    \"industry\": \"Industrial IoT\",
    \"email\": \"contact@demo-$RUN_ID.ro\"
  }")
echo "$ENROLL_RESP"
COMPANY_ID=$(json_val "$ENROLL_RESP" "id")
echo "COMPANY_ID extras: $COMPANY_ID"

echo -e "\n--- [4/12] Listare companii PENDING & Aprobare de către PLATFORM_ADMIN ---"
curl -s -X GET "$MGMT_URL/api/admin/companies?status=PENDING" \
  -H "Authorization: Bearer $TOKEN_ADMIN"
echo ""
curl -s -X PATCH "$MGMT_URL/api/admin/companies/$COMPANY_ID/approve" \
  -H "Authorization: Bearer $TOKEN_ADMIN"
echo ""

TOKEN_COMPANY_ADMIN=$(get_token "$VIEWER_USER" "$VIEWER_PASS")

echo -e "\n--- [5/12] Înregistrare Gateway IoT (Colecția C) ---"
DEV_RESP=$(curl -s -X POST "$MGMT_URL/api/devices" \
  -H "Authorization: Bearer $TOKEN_COMPANY_ADMIN" \
  -H "Content-Type: application/json" \
  -d "{\"deviceIdentifier\": \"gw-factory-$RUN_ID\"}")
echo "$DEV_RESP"
DEVICE_ID=$(json_val "$DEV_RESP" "id")
API_KEY=$(json_val "$DEV_RESP" "apiKey")
echo "DEVICE_ID: $DEVICE_ID"
echo "API_KEY  : $API_KEY"

echo -e "\n--- [6/12] Listare dispozitive ale companiei ---"
curl -s -X GET "$MGMT_URL/api/devices" \
  -H "Authorization: Bearer $TOKEN_COMPANY_ADMIN"
echo ""

echo -e "\n--- [7/12] Sincronizare politică & Telemetrie normală (Colecția D) ---"
curl -s -X GET "$TELEM_URL/api/devices/sync-policy" \
  -H "X-API-KEY: $API_KEY"
echo ""
curl -s -X POST "$TELEM_URL/api/telemetry" \
  -H "X-API-KEY: $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "attackType": "NORMAL",
    "confidence": 0.05,
    "severity": "LOW",
    "sourceIp": "192.168.1.10",
    "targetPort": 443,
    "packetRate": 120.5
  }'
echo ""

echo -e "\n--- [8/12] Simulare atac HIGH -> Declanșare AUTO_QUARANTINED în Redis ---"
curl -s -X POST "$TELEM_URL/api/telemetry" \
  -H "X-API-KEY: $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "attackType": "DDOS_SYN_FLOOD",
    "confidence": 0.96,
    "severity": "HIGH",
    "sourceIp": "45.33.22.11",
    "targetPort": 80,
    "packetRate": 15400.0
  }'
echo ""

HTTP_QUAR=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$TELEM_URL/api/telemetry" \
  -H "X-API-KEY: $API_KEY" \
  -H "Content-Type: application/json" \
  -d '{"attackType": "NORMAL", "confidence": 0.02}')
echo "Status pachet trimis în timpul carantinei (așteptat 403): $HTTP_QUAR"

echo -e "\n--- [9/12] Vizualizare alerte & Resetare carantină (Colecția E) ---"
curl -s -X GET "$MGMT_URL/api/company/alerts" \
  -H "Authorization: Bearer $TOKEN_COMPANY_ADMIN"
echo ""
curl -s -X POST "$MGMT_URL/api/devices/$DEVICE_ID/reset-quarantine" \
  -H "Authorization: Bearer $TOKEN_COMPANY_ADMIN"
echo ""

echo -e "\n--- [10/12] Actualizare politică globală (PLATFORM_ADMIN) ---"
curl -s -X PUT "$MGMT_URL/api/admin/policies" \
  -H "Authorization: Bearer $TOKEN_ADMIN" \
  -H "Content-Type: application/json" \
  -d '{
    "anomalyThreshold": 0.75,
    "maxConsecutiveAttacks": 3,
    "quarantineDurationSeconds": 60,
    "blockedPorts": "[22, 23, 3389]"
  }'
echo ""

echo -e "\n--- [11/12] Verificare rute publice (fără autentificare) ---"
curl -s -X GET "$MGMT_URL/api/public/statistics"
echo ""

echo -e "\n--- [12/12] Block / Unblock (PLATFORM_ADMIN) & Delete (COMPANY_ADMIN) ---"
curl -s -X PATCH "$MGMT_URL/api/admin/devices/$DEVICE_ID/block" \
  -H "Authorization: Bearer $TOKEN_ADMIN"
echo ""
curl -s -X PATCH "$MGMT_URL/api/admin/devices/$DEVICE_ID/unblock" \
  -H "Authorization: Bearer $TOKEN_ADMIN"
echo ""
HTTP_DEL=$(curl -s -o /dev/null -w "%{http_code}" -X DELETE "$MGMT_URL/api/devices/$DEVICE_ID" \
  -H "Authorization: Bearer $TOKEN_COMPANY_ADMIN")
echo "Status ștergere device (așteptat 200/204): $HTTP_DEL"
