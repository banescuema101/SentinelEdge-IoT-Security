# SentinelEdge IoT - end-to-end REST demo against a running stack.
# Usage: ./demo.ps1   (add -SkipQuarantineWait to skip the quarantine TTL wait)
# Needs the stack up and the 'sentineledge' Keycloak realm imported.

[CmdletBinding()]
param(
    [string]$DeviceBaseUrl    = "http://localhost:8081",
    [string]$TelemetryBaseUrl = "http://localhost:8085",
    [string]$KeycloakBaseUrl  = "http://localhost:8180",
    [string]$Realm            = "sentineledge",
    [string]$ClientId         = "sentineledge_api",
    [string]$ClientSecret     = "uTqW8lyaIPnKCFfXq274AxYltBoECBB5",
    [switch]$SkipQuarantineWait
)

$ErrorActionPreference = "Stop"

# Reads a property that may be absent, without tripping on PS 5.1 behavior.
function Get-Prop {
    param($Object, [string]$Name)
    if ($null -eq $Object) { return $null }
    $p = $Object.PSObject.Properties[$Name]
    if ($p) { return $p.Value }
    return $null
}

$script:StepNumber = 0

function Write-Section {
    param([string]$Title)
    Write-Host ""
    Write-Host ("=" * 78) -ForegroundColor DarkCyan
    Write-Host "  $Title" -ForegroundColor Cyan
    Write-Host ("=" * 78) -ForegroundColor DarkCyan
}

function Write-Step {
    param([string]$Text)
    $script:StepNumber++
    Write-Host ""
    Write-Host ("[{0:00}] {1}" -f $script:StepNumber, $Text) -ForegroundColor Yellow
}

function Write-Ok   { param([string]$m) Write-Host "     OK   $m" -ForegroundColor Green }
function Write-Info { param([string]$m) Write-Host "     ->   $m" -ForegroundColor Gray }
function Write-Bad  { param([string]$m) Write-Host "     FAIL $m" -ForegroundColor Red }

function Show-Json {
    param($Object, [int]$Indent = 5)
    $pad = " " * $Indent
    ($Object | ConvertTo-Json -Depth 8) -split "`n" | ForEach-Object { Write-Host "$pad$_" -ForegroundColor DarkGray }
}

function ConvertFrom-JsonSafe {
    param([string]$Text)
    if ([string]::IsNullOrWhiteSpace($Text)) { return $null }
    try { return $Text | ConvertFrom-Json } catch { return $Text }
}

# Runs a request and returns { Status; Body } without throwing on HTTP errors,
# so expected failures (401/403/404/409/429) can be asserted. Works on PS 5.1 and 7+.
function Invoke-Api {
    param(
        [Parameter(Mandatory)][string]$Method,
        [Parameter(Mandatory)][string]$Url,
        [hashtable]$Headers = @{},
        $Body,
        [string]$ContentType = "application/json"
    )

    $params = @{
        Method          = $Method
        Uri             = $Url
        Headers         = $Headers
        UseBasicParsing = $true
        ErrorAction     = "Stop"
    }
    if ($null -ne $Body) {
        if ($Body -is [string]) { $params.Body = $Body }
        else                    { $params.Body = ($Body | ConvertTo-Json -Depth 8) }
        $params.ContentType = $ContentType
    }

    try {
        $resp = Invoke-WebRequest @params
        return [pscustomobject]@{ Status = [int]$resp.StatusCode; Body = (ConvertFrom-JsonSafe $resp.Content) }
    }
    catch [System.Net.WebException] {
        $webResp = $_.Exception.Response
        if ($null -ne $webResp) {
            $status = [int]$webResp.StatusCode
            $reader = New-Object System.IO.StreamReader($webResp.GetResponseStream())
            $content = $reader.ReadToEnd()
            $reader.Close()
            return [pscustomobject]@{ Status = $status; Body = (ConvertFrom-JsonSafe $content) }
        }
        throw "Request $Method $Url failed (no HTTP response): $($_.Exception.Message)"
    }
    catch {
        # PowerShell 7 wraps HTTP errors in HttpResponseException; extract the code.
        $ex = $_.Exception
        if ($ex.PSObject.Properties.Name -contains 'Response' -and $null -ne $ex.Response) {
            $status = [int]$ex.Response.StatusCode
            $content = $null
            if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $content = $_.ErrorDetails.Message }
            return [pscustomobject]@{ Status = $status; Body = (ConvertFrom-JsonSafe $content) }
        }
        throw "Request $Method $Url failed: $($ex.Message)"
    }
}

function Assert-Status {
    param(
        [Parameter(Mandatory)]$Result,
        [Parameter(Mandatory)][int[]]$Expected,
        [string]$What = "request"
    )
    if ($Expected -contains $Result.Status) {
        Write-Ok "$What -> HTTP $($Result.Status)"
        return $true
    }
    Write-Bad "$What -> HTTP $($Result.Status) (expected $($Expected -join '/'))"
    if ($Result.Body) { Show-Json $Result.Body }
    throw "Unexpected HTTP $($Result.Status) for $What"
}

function Get-Token {
    param([string]$Username, [string]$Password)

    $tokenUrl = "$KeycloakBaseUrl/realms/$Realm/protocol/openid-connect/token"
    $form = @{
        grant_type    = "password"
        client_id     = $ClientId
        client_secret = $ClientSecret
        username      = $Username
        password      = $Password
    }
    $resp = Invoke-RestMethod -Method Post -Uri $tokenUrl -Body $form `
        -ContentType "application/x-www-form-urlencoded" -ErrorAction Stop
    return $resp.access_token
}

function Bearer { param([string]$Token) return @{ Authorization = "Bearer $Token" } }

# 0. Pre-flight
Write-Section "SentinelEdge IoT - End-to-End API Demo"
Write-Info "device-management-service : $DeviceBaseUrl"
Write-Info "telemetry-ingestion-service: $TelemetryBaseUrl"
Write-Info "Keycloak                   : $KeycloakBaseUrl (realm '$Realm')"

Write-Step "Health check (Spring Boot Actuator)"
$h1 = Invoke-Api -Method GET -Url "$DeviceBaseUrl/actuator/health"
Assert-Status -Result $h1 -Expected 200 -What "device-management health" | Out-Null
Write-Info "status = $(Get-Prop $h1.Body 'status')"
$h2 = Invoke-Api -Method GET -Url "$TelemetryBaseUrl/actuator/health"
Assert-Status -Result $h2 -Expected 200 -What "telemetry-ingestion health" | Out-Null
Write-Info "status = $(Get-Prop $h2.Body 'status')"

# 1. Authentication
Write-Section "1. Authentication (Keycloak OIDC password grant)"

Write-Step "Request JWT for PLATFORM_ADMIN (admin_platform)"
$adminToken = Get-Token -Username "admin_platform" -Password "admin"
Write-Ok "token acquired (length $($adminToken.Length))"

Write-Step "Request JWT for COMPANY_ADMIN (manager)"
$managerToken = Get-Token -Username "manager" -Password "manager"
Write-Ok "token acquired (length $($managerToken.Length))"

Write-Step "Request JWT for VIEWER (viewer)"
$viewerToken = Get-Token -Username "viewer" -Password "viewer"
Write-Ok "token acquired (length $($viewerToken.Length))"

# 2. Public & profile endpoints
Write-Section "2. Profile & Public Threat Intelligence"

Write-Step "POST /api/users/sync (viewer)"
$r = Invoke-Api -Method POST -Url "$DeviceBaseUrl/api/users/sync" -Headers (Bearer $viewerToken)
Assert-Status -Result $r -Expected 200 -What "viewer sync" | Out-Null
Write-Info "role=$($r.Body.role)  email=$($r.Body.email)"

Write-Step "GET /api/users/me (viewer)"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/users/me" -Headers (Bearer $viewerToken)
Assert-Status -Result $r -Expected 200 -What "viewer profile" | Out-Null

Write-Step "GET /api/users/me without a token - expect 401"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/users/me"
Assert-Status -Result $r -Expected 401 -What "unauthenticated profile" | Out-Null

Write-Step "GET /api/public/threat-feed (no auth required)"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/public/threat-feed"
Assert-Status -Result $r -Expected 200 -What "public threat feed" | Out-Null
Write-Info "recent anonymized threats: $(@($r.Body).Count)"

Write-Step "GET /api/public/statistics"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/public/statistics"
Assert-Status -Result $r -Expected 200 -What "public statistics" | Out-Null
Show-Json $r.Body

# 3. Company onboarding
Write-Section "3. Company Onboarding & RBAC"

Write-Step "POST /api/users/sync (manager)"
$r = Invoke-Api -Method POST -Url "$DeviceBaseUrl/api/users/sync" -Headers (Bearer $managerToken)
Assert-Status -Result $r -Expected 200 -What "manager sync" | Out-Null
$managerProfile = $r.Body
Write-Info "role=$(Get-Prop $managerProfile 'role')  company=$(Get-Prop $managerProfile 'companyName')"

# unique name/cui per run so it can be re-run
$stamp     = (Get-Date).ToString("yyyyMMddHHmmss")
$companyCui = "RO$stamp"
$companyName = "Demo Secure Buildings $stamp"

$existingCompanyId = Get-Prop $managerProfile 'companyId'
if ($null -ne $existingCompanyId) {
    Write-Info "manager already belongs to company '$(Get-Prop $managerProfile 'companyName')' (status=$(Get-Prop $managerProfile 'companyStatus')); reusing it."
    $companyId = $existingCompanyId
}
else {
    Write-Step "POST /api/companies/enroll (manager)"
    $enrollBody = @{
        name     = $companyName
        cui      = $companyCui
        industry = "Smart Buildings"
        email    = "security@demo-buildings.ro"
    }
    $r = Invoke-Api -Method POST -Url "$DeviceBaseUrl/api/companies/enroll" -Headers (Bearer $managerToken) -Body $enrollBody
    Assert-Status -Result $r -Expected 201 -What "company enroll" | Out-Null
    $companyId = $r.Body.id
    Write-Info "companyId=$companyId  status=$($r.Body.status)"
}

Write-Step "GET /api/devices as VIEWER - expect 403"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/devices" -Headers (Bearer $viewerToken)
Assert-Status -Result $r -Expected 403 -What "viewer forbidden on /devices" | Out-Null

# 4. Platform administration
Write-Section "4. Platform Governance (PLATFORM_ADMIN)"

Write-Step "POST /api/users/sync (admin_platform)"
$r = Invoke-Api -Method POST -Url "$DeviceBaseUrl/api/users/sync" -Headers (Bearer $adminToken)
Assert-Status -Result $r -Expected 200 -What "admin sync" | Out-Null

Write-Step "GET /api/admin/companies?status=PENDING"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/admin/companies?status=PENDING" -Headers (Bearer $adminToken)
Assert-Status -Result $r -Expected 200 -What "list pending companies" | Out-Null
Write-Info "pending companies: $(@($r.Body).Count)"

Write-Step "GET /api/admin/companies as COMPANY_ADMIN - expect 403"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/admin/companies" -Headers (Bearer $managerToken)
Assert-Status -Result $r -Expected 403 -What "manager forbidden on admin endpoint" | Out-Null

Write-Step "PATCH /api/admin/companies/{id}/approve"
$r = Invoke-Api -Method PATCH -Url "$DeviceBaseUrl/api/admin/companies/$companyId/approve" -Headers (Bearer $adminToken)
Assert-Status -Result $r -Expected 200 -What "approve company" | Out-Null
Write-Info "company status now: $($r.Body.status)"

Write-Step "PUT /api/admin/policies"
$policyBody = @{
    anomalyThreshold          = 0.85
    maxConsecutiveAttacks     = 3
    quarantineDurationSeconds = 20   # short TTL to show auto-healing quickly
    blockedPorts              = "[21, 23, 445, 3306, 5432]"
}
$r = Invoke-Api -Method PUT -Url "$DeviceBaseUrl/api/admin/policies" -Headers (Bearer $adminToken) -Body $policyBody
Assert-Status -Result $r -Expected 200 -What "update policy" | Out-Null
$policyVersion = $r.Body.policyVersion
$quarantineSeconds = $r.Body.quarantineDurationSeconds
Write-Info "new policy version=$policyVersion  quarantine=${quarantineSeconds}s  maxConsecutive=$($r.Body.maxConsecutiveAttacks)"

# 5. Device registration
Write-Section "5. Device Registration (COMPANY_ADMIN)"

Write-Step "POST /api/devices - register a gateway, receive one-time X-API-KEY"
$deviceBody = @{ deviceIdentifier = "edge-gateway-demo-$stamp" }
$r = Invoke-Api -Method POST -Url "$DeviceBaseUrl/api/devices" -Headers (Bearer $managerToken) -Body $deviceBody
Assert-Status -Result $r -Expected 201 -What "register device" | Out-Null
$deviceId = $r.Body.id
$apiKey   = $r.Body.apiKey
Write-Info "deviceId=$deviceId"
Write-Info "X-API-KEY=$apiKey   (shown once, stored only as SHA-256 hash)"

Write-Step "GET /api/devices"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/devices" -Headers (Bearer $managerToken)
Assert-Status -Result $r -Expected 200 -What "list devices" | Out-Null
Write-Info "company devices: $(@($r.Body).Count)"

# 6. Edge telemetry ingestion
Write-Section "6. Edge Telemetry Ingestion & Autonomous Mitigation"

$apiKeyHeader = @{ "X-API-KEY" = $apiKey }

Write-Step "POST /api/telemetry with an invalid X-API-KEY - expect 401/403"
$r = Invoke-Api -Method POST -Url "$TelemetryBaseUrl/api/telemetry" `
    -Headers @{ "X-API-KEY" = "sk_live_invalid000000000000000000000000" } `
    -Body @{ attackType = "NORMAL"; severity = "LOW"; sourceIp = "10.0.0.1"; targetPort = 443; packetRate = 90.0; confidence = 0.05 }
Assert-Status -Result $r -Expected @(401, 403) -What "invalid api key" | Out-Null

Write-Step "GET /api/devices/sync-policy"
$r = Invoke-Api -Method GET -Url "$TelemetryBaseUrl/api/devices/sync-policy" -Headers $apiKeyHeader
Assert-Status -Result $r -Expected 200 -What "sync policy" | Out-Null
Write-Info "policyVersion=$($r.Body.policyVersion)  deviceStatus=$($r.Body.deviceStatus)  blockedPorts=$($r.Body.blockedPorts)"

Write-Step "POST /api/telemetry - NORMAL traffic"
$r = Invoke-Api -Method POST -Url "$TelemetryBaseUrl/api/telemetry" -Headers $apiKeyHeader `
    -Body @{ attackType = "NORMAL"; severity = "LOW"; sourceIp = "10.0.1.42"; targetPort = 443; packetRate = 95.0; confidence = 0.08 }
Assert-Status -Result $r -Expected 200 -What "normal telemetry" | Out-Null
Write-Info "status: $($r.Body.status)"

Write-Step "POST /api/telemetry x3 HIGH-severity anomalies - drive auto-quarantine"
$quarantined = $false
for ($i = 1; $i -le 3; $i++) {
    $r = Invoke-Api -Method POST -Url "$TelemetryBaseUrl/api/telemetry" -Headers $apiKeyHeader `
        -Body @{ attackType = "SYN_Flood"; severity = "HIGH"; sourceIp = "192.168.50.77"; targetPort = 8080; packetRate = 4500.0; confidence = 0.97 }
    if ($r.Status -eq 200) {
        Write-Info "attack $i -> 200 : $($r.Body.status)"
        if ($r.Body.status -match "QUARANTINED") { $quarantined = $true; break }
    }
    elseif ($r.Status -eq 403) {
        Write-Info "attack $i -> 403 : device already quarantined"
        $quarantined = $true
        break
    }
    else {
        Assert-Status -Result $r -Expected @(200, 403) -What "attack telemetry $i" | Out-Null
    }
}
if ($quarantined) { Write-Ok "device transitioned to AUTO_QUARANTINED" }
else { Write-Info "device not yet quarantined (policy threshold may differ)" }

Write-Step "POST /api/telemetry while quarantined - expect 403 Forbidden"
$r = Invoke-Api -Method POST -Url "$TelemetryBaseUrl/api/telemetry" -Headers $apiKeyHeader `
    -Body @{ attackType = "SYN_Flood"; severity = "HIGH"; sourceIp = "192.168.50.77"; targetPort = 8080; packetRate = 4500.0; confidence = 0.97 }
Assert-Status -Result $r -Expected 403 -What "telemetry rejected during quarantine" | Out-Null

Write-Step "GET /api/company/alerts (manager)"
$r = Invoke-Api -Method GET -Url "$DeviceBaseUrl/api/company/alerts" -Headers (Bearer $managerToken)
Assert-Status -Result $r -Expected 200 -What "company alerts" | Out-Null
Write-Info "alerts recorded for this company: $(@($r.Body).Count)"

if (-not $SkipQuarantineWait) {
    $wait = [int]$quarantineSeconds + 3
    Write-Step "Wait ${wait}s for the quarantine TTL to expire"
    Start-Sleep -Seconds $wait
    Write-Step "POST /api/devices/{id}/reset-quarantine (manager)"
    $r = Invoke-Api -Method POST -Url "$DeviceBaseUrl/api/devices/$deviceId/reset-quarantine" -Headers (Bearer $managerToken)
    Assert-Status -Result $r -Expected 200 -What "reset quarantine" | Out-Null
    Write-Info "device status: $($r.Body.status)"
}
else {
    Write-Info "SkipQuarantineWait set - skipping TTL wait and manual reset."
}

Write-Step "POST /api/telemetry - CRITICAL attack -> BAN"
$r = Invoke-Api -Method POST -Url "$TelemetryBaseUrl/api/telemetry" -Headers $apiKeyHeader `
    -Body @{ attackType = "Ransomware_C2"; severity = "CRITICAL"; sourceIp = "185.220.101.4"; targetPort = 4444; packetRate = 9800.0; confidence = 0.99 }
# active -> 200 with BANNED verdict; still quarantined -> 403
Assert-Status -Result $r -Expected @(200, 403) -What "critical attack" | Out-Null
if ($r.Status -eq 200) { Write-Info "verdict: $($r.Body.status)" }

Write-Step "POST /api/telemetry after BAN - expect 403"
$r = Invoke-Api -Method POST -Url "$TelemetryBaseUrl/api/telemetry" -Headers $apiKeyHeader `
    -Body @{ attackType = "Ransomware_C2"; severity = "CRITICAL"; sourceIp = "185.220.101.4"; targetPort = 4444; packetRate = 9800.0; confidence = 0.99 }
Assert-Status -Result $r -Expected 403 -What "telemetry rejected after ban" | Out-Null

# 7. Admin device control + cleanup
Write-Section "7. Admin Device Control & Cleanup"

Write-Step "PATCH /api/admin/devices/{id}/unblock (admin)"
$r = Invoke-Api -Method PATCH -Url "$DeviceBaseUrl/api/admin/devices/$deviceId/unblock" -Headers (Bearer $adminToken)
Assert-Status -Result $r -Expected 200 -What "unblock device" | Out-Null
Write-Info "device status: $($r.Body.status)"

Write-Step "PATCH /api/admin/devices/{id}/block (admin)"
$r = Invoke-Api -Method PATCH -Url "$DeviceBaseUrl/api/admin/devices/$deviceId/block" -Headers (Bearer $adminToken)
Assert-Status -Result $r -Expected 200 -What "block device" | Out-Null
Write-Info "device status: $($r.Body.status)"

Write-Step "DELETE /api/devices/{id} (manager)"
$r = Invoke-Api -Method DELETE -Url "$DeviceBaseUrl/api/devices/$deviceId" -Headers (Bearer $managerToken)
Assert-Status -Result $r -Expected 204 -What "delete device" | Out-Null

Write-Section "Demo complete - every REST endpoint exercised successfully."
Write-Host ""
Write-Host "  Endpoints covered:" -ForegroundColor Cyan
@(
    "POST   /api/users/sync",
    "GET    /api/users/me",
    "GET    /api/public/threat-feed",
    "GET    /api/public/statistics",
    "POST   /api/companies/enroll",
    "POST   /api/devices",
    "GET    /api/devices",
    "GET    /api/company/alerts",
    "POST   /api/devices/{id}/reset-quarantine",
    "DELETE /api/devices/{id}",
    "GET    /api/admin/companies",
    "PATCH  /api/admin/companies/{id}/approve",
    "PATCH  /api/admin/companies/{id}/reject (collection only)",
    "PUT    /api/admin/policies",
    "PATCH  /api/admin/devices/{id}/block",
    "PATCH  /api/admin/devices/{id}/unblock",
    "POST   /api/telemetry",
    "GET    /api/devices/sync-policy"
) | ForEach-Object { Write-Host "    $_" -ForegroundColor DarkGray }
Write-Host ""
