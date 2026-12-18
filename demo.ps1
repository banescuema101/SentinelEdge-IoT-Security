$ErrorActionPreference = "Stop"

$KC_URL    = "http://localhost:8180/realms/sentineledge/protocol/openid-connect/token"
$MGMT_URL  = "http://localhost:8081"
$TELEM_URL = "http://localhost:8085"

# 1. Preia automat secretul real al clientului sentineledge_api din Keycloak
$kcAdminTok = (Invoke-RestMethod -Method Post -Uri "http://localhost:8180/realms/master/protocol/openid-connect/token" `
    -ContentType "application/x-www-form-urlencoded" -Body @{
        grant_type = "password"; client_id = "admin-cli"; username = "admin"; password = "admin"
    }).access_token

$kcClients = Invoke-RestMethod -Method Get -Uri "http://localhost:8180/admin/realms/sentineledge/clients?clientId=sentineledge_api" `
    -Headers @{ Authorization = "Bearer $kcAdminTok" }

$CLIENT_ID     = "sentineledge_api"
$CLIENT_SECRET = $kcClients[0].secret

# Conturile tale existente
$VIEWER_USER = "viewer"
$VIEWER_PASS = "viewer"
$ADMIN_USER  = "admin_platform"
$ADMIN_PASS  = "admin"

$RUN_ID = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()

function Get-KeycloakToken($user, $pass) {
    $body = @{
        grant_type = "password"
        client_id  = $CLIENT_ID
        username   = $user
        password   = $pass
    }
    if ($CLIENT_SECRET) { $body["client_secret"] = $CLIENT_SECRET }
    return (Invoke-RestMethod -Method Post -Uri $KC_URL -ContentType "application/x-www-form-urlencoded" -Body $body).access_token
}

Write-Host "`n--- [1/12] Obtinere token-uri JWT ($VIEWER_USER & $ADMIN_USER) ---" -ForegroundColor Cyan
$TOKEN_VIEWER = Get-KeycloakToken $VIEWER_USER $VIEWER_PASS
$TOKEN_ADMIN  = Get-KeycloakToken $ADMIN_USER $ADMIN_PASS
Write-Host "Token-uri obtinute cu succes!" -ForegroundColor Green

$headersViewer = @{ Authorization = "Bearer $TOKEN_VIEWER" }
$headersAdmin  = @{ Authorization = "Bearer $TOKEN_ADMIN" }

Write-Host "`n--- [2/12] Sincronizare user & verificare RBAC ---" -ForegroundColor Cyan
Invoke-RestMethod -Method Post -Uri "$MGMT_URL/api/users/sync" -Headers $headersViewer | ConvertTo-Json -Compress
try {
    Invoke-RestMethod -Method Get -Uri "$MGMT_URL/api/admin/companies" -Headers $headersViewer | Out-Null
} catch {
    Write-Host "Status VIEWER pe /api/admin/companies (asteptat 403): $($_.Exception.Response.StatusCode.value__)" -ForegroundColor Green
}

Write-Host "`n--- [3/12] Inrolare companie noua ---" -ForegroundColor Cyan
$enrollBody = @{
    name     = "Demo Edge SRL $RUN_ID"
    cui      = "RO$RUN_ID"
    industry = "Industrial IoT"
    email    = "contact@demo-$RUN_ID.ro"
} | ConvertTo-Json
$company = Invoke-RestMethod -Method Post -Uri "$MGMT_URL/api/companies/enroll" -Headers $headersViewer -ContentType "application/json" -Body $enrollBody
$COMPANY_ID = $company.id
Write-Host "Companie creata cu ID: $COMPANY_ID (status: $($company.status))" -ForegroundColor Green

Write-Host "`n--- [4/12] Aprobare companie de catre PLATFORM_ADMIN ---" -ForegroundColor Cyan
$approved = Invoke-RestMethod -Method Patch -Uri "$MGMT_URL/api/admin/companies/$COMPANY_ID/approve" -Headers $headersAdmin
Write-Host "Status nou companie: $($approved.status)" -ForegroundColor Green

$TOKEN_COMPANY_ADMIN = Get-KeycloakToken $VIEWER_USER $VIEWER_PASS
$headersCompAdmin = @{ Authorization = "Bearer $TOKEN_COMPANY_ADMIN" }

Write-Host "`n--- [5/12] Inregistrare Gateway IoT ---" -ForegroundColor Cyan
$devBody = @{ deviceIdentifier = "gw-factory-$RUN_ID" } | ConvertTo-Json
$device = Invoke-RestMethod -Method Post -Uri "$MGMT_URL/api/devices" -Headers $headersCompAdmin -ContentType "application/json" -Body $devBody
$DEVICE_ID = $device.id
$API_KEY   = $device.apiKey
Write-Host "Device ID: $DEVICE_ID | API_KEY: $API_KEY" -ForegroundColor Green

$headersDevice = @{ "X-API-KEY" = $API_KEY }

Write-Host "`n--- [6/12] Sincronizare politica & Telemetrie normala ---" -ForegroundColor Cyan
Invoke-RestMethod -Method Get -Uri "$TELEM_URL/api/devices/sync-policy" -Headers $headersDevice | ConvertTo-Json -Compress
$normalPkt = @{
    attackType = "NORMAL"; confidence = 0.05; severity = "LOW"
    sourceIp = "192.168.1.10"; targetPort = 443; packetRate = 120.5
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$TELEM_URL/api/telemetry" -Headers $headersDevice -ContentType "application/json" -Body $normalPkt | ConvertTo-Json -Compress

Write-Host "`n--- [7/12] Simulare atac HIGH -> Declansare AUTO_QUARANTINED ---" -ForegroundColor Cyan
$attackPkt = @{
    attackType = "DDOS_SYN_FLOOD"; confidence = 0.96; severity = "HIGH"
    sourceIp = "45.33.22.11"; targetPort = 80; packetRate = 15400.0
} | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$TELEM_URL/api/telemetry" -Headers $headersDevice -ContentType "application/json" -Body $attackPkt | ConvertTo-Json -Compress

try {
    Invoke-RestMethod -Method Post -Uri "$TELEM_URL/api/telemetry" -Headers $headersDevice -ContentType "application/json" -Body $normalPkt | Out-Null
} catch {
    Write-Host "Status pachet in timpul carantinei (asteptat 403): $($_.Exception.Response.StatusCode.value__)" -ForegroundColor Green
}

Write-Host "`n--- [8/12] Alerte companie & Resetare carantina ---" -ForegroundColor Cyan
$alerts = Invoke-RestMethod -Method Get -Uri "$MGMT_URL/api/company/alerts" -Headers $headersCompAdmin
Write-Host "Numar alerte companie: $($alerts.Count)" -ForegroundColor Green
Invoke-RestMethod -Method Post -Uri "$MGMT_URL/api/devices/$DEVICE_ID/reset-quarantine" -Headers $headersCompAdmin | ConvertTo-Json -Compress

Write-Host "`n--- [9/12] Actualizare politica globala (PLATFORM_ADMIN) ---" -ForegroundColor Cyan
$polBody = @{
    anomalyThreshold = 0.75; maxConsecutiveAttacks = 3
    quarantineDurationSeconds = 60; blockedPorts = "[22, 23, 3389]"
} | ConvertTo-Json
Invoke-RestMethod -Method Put -Uri "$MGMT_URL/api/admin/policies" -Headers $headersAdmin -ContentType "application/json" -Body $polBody | ConvertTo-Json -Compress

Write-Host "`n--- [10/12] Statistici publice ---" -ForegroundColor Cyan
Invoke-RestMethod -Method Get -Uri "$MGMT_URL/api/public/statistics" | ConvertTo-Json -Compress

Write-Host "`n--- [11/12] Block / Unblock (PLATFORM_ADMIN) ---" -ForegroundColor Cyan
Invoke-RestMethod -Method Patch -Uri "$MGMT_URL/api/admin/devices/$DEVICE_ID/block" -Headers $headersAdmin | ConvertTo-Json -Compress
Invoke-RestMethod -Method Patch -Uri "$MGMT_URL/api/admin/devices/$DEVICE_ID/unblock" -Headers $headersAdmin | ConvertTo-Json -Compress

Write-Host "`n--- [12/12] Stergere device de test ---" -ForegroundColor Cyan
Invoke-RestMethod -Method Delete -Uri "$MGMT_URL/api/devices/$DEVICE_ID" -Headers $headersCompAdmin | Out-Null
Write-Host "TOT FLUXUL A TRECUT CU SUCCES!" -ForegroundColor Green