$ErrorActionPreference = 'Continue'
$root = Split-Path -Parent $MyInvocation.MyCommand.Definition
Write-Host 'Ensuring MySQL80 service...'
$mysqlSvc = Get-Service -Name 'MySQL80' -ErrorAction SilentlyContinue
if ($mysqlSvc -and ($mysqlSvc.Status -ne 'Running')) { Start-Service -Name 'MySQL80' -ErrorAction SilentlyContinue; Start-Sleep -Seconds 3 }
if (-not $mysqlSvc) { Write-Host 'WARN: MySQL80 service not found' } else { Write-Host 'MySQL is up.' }
$pids = netstat -ano | Select-String ':8080' | Select-String 'LISTENING' | ForEach-Object { ($_ -split '\s+')[-1] } | Sort-Object -Unique
foreach ($p in $pids) { taskkill /PID $p /T /F 2>$null; Write-Host ('killed 8080 ' + $p) }
Start-Sleep -Seconds 2
# Production JWT secret: read from local uncommitted file; generate and persist a strong random secret if missing
# This avoids invalidating issued tokens on every restart; the secret is not committed (gitignored)
$secretDir = Join-Path $root 'deploy/.secrets'
$secretFile = Join-Path $secretDir 'jwt-secret'
if (-not (Test-Path $secretFile)) {
    if (-not (Test-Path $secretDir)) { New-Item -ItemType Directory -Path $secretDir -Force | Out-Null }
    $bytes = New-Object byte[] 48
    (New-Object System.Security.Cryptography.RNGCryptoServiceProvider).GetBytes($bytes)
    $hex = ($bytes | ForEach-Object { $_.ToString('x2') }) -join ''
    Set-Content -Path $secretFile -Value $hex -Encoding ASCII
    Write-Host 'Generated new JWT_SECRET (persisted locally, not committed)'
}
$env:JWT_SECRET = (Get-Content -Path $secretFile -Raw).Trim()
# Production DB password: read from local uncommitted file and inject; no plaintext default in config (S-02)
$dbPwdFile = Join-Path $secretDir 'db-password'
if (Test-Path $dbPwdFile) {
    $env:DB_PASSWORD = (Get-Content -Path $dbPwdFile -Raw).Trim()
} elseif (-not $env:DB_PASSWORD) {
    Write-Host 'ERROR: DB_PASSWORD not set and deploy/.secrets/db-password missing. Aborting.'
    exit 1
}
# LiuXun open-platform credentials: read from gitignored secrets, never in config/repo.
# Set LIUXUN_MOCK=true in the environment to force mock mode for local smoke tests.
$liuxunSecretFile = Join-Path $secretDir 'liuxun-client-secret'
if (-not $env:LIUXUN_MOCK) { $env:LIUXUN_MOCK = 'false' }
if (-not $env:LIUXUN_CLIENT_SECRET -and (Test-Path $liuxunSecretFile)) {
    $env:LIUXUN_CLIENT_SECRET = (Get-Content -Path $liuxunSecretFile -Raw).Trim()
}
if (-not $env:LIUXUN_CLIENT_ID) { $env:LIUXUN_CLIENT_ID = '100000050' }
if (-not $env:LIUXUN_APP_ID) { $env:LIUXUN_APP_ID = 'f5f2b942-4044-4791-8424-53b82bc99758' }
if (-not $env:LIUXUN_REDIRECT_URI) { $env:LIUXUN_REDIRECT_URI = 'http://192.168.60.66/oauth/callback' }
# LiuXun approval flow-completion push signing key: read from gitignored secrets, never in config/repo.
$approvalPushSecretFile = Join-Path $secretDir 'liuxun-approval-push-secret'
if (-not $env:LIUXUN_APPROVAL_PUSH_SECRET -and (Test-Path $approvalPushSecretFile)) {
    $env:LIUXUN_APPROVAL_PUSH_SECRET = (Get-Content -Path $approvalPushSecretFile -Raw).Trim()
}
# Draft/save and user/by-phone live on the FlowService, NOT on the open-platform base URL.
# Default the dedicated draft base URL so prod never falls back to the OAuth host (302 to login).
if (-not $env:LIUXUN_APPROVAL_DRAFT_BASE_URL) {
    $env:LIUXUN_APPROVAL_DRAFT_BASE_URL = 'http://172.21.21.118:31800'
}
# CORS allowed origins: keep https://localhost for the desktop entry; the mobile LiuXun
# WebView loads the app from the LiuXun gateway origin below (captured from access.log).
# Do NOT widen to '*' - credentials are enabled and this must stay an explicit allowlist.
if (-not $env:CORS_ALLOWED_ORIGINS) {
    $env:CORS_ALLOWED_ORIGINS = 'https://localhost,https://syy50-zcgl-testsafeapp.liuxun.fzidt.com:44330'
}
Write-Host ('LiuXun mode: mock=' + $env:LIUXUN_MOCK + ' client=' + $env:LIUXUN_CLIENT_ID)
Write-Host ('CORS allowed origins: ' + $env:CORS_ALLOWED_ORIGINS)
$java = 'java'
if ($env:JAVA_HOME) { $java = Join-Path $env:JAVA_HOME 'bin/java.exe' }
$jar = Join-Path $root 'fams-backend/target/fams-backend-1.0.0-SNAPSHOT.jar'
Write-Host ('Starting backend jar: ' + $jar)
# Switch the new console to UTF-8 (chcp 65001) so logback UTF-8 console output is readable.
# Direct Start-Process of java.exe cannot set the new window's code page, so cmd /c is required here.
$javaCmd = '"' + $java + '" -Dfile.encoding=UTF-8 -jar "' + $jar + '" --spring.profiles.active=prod'
Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', ('chcp 65001 >NUL && ' + $javaCmd)) -WorkingDirectory (Join-Path $root 'fams-backend') -WindowStyle Normal
$nginxDir = Join-Path $root 'deploy/nginx'
$nginx = Join-Path $nginxDir 'nginx.exe'
# Stop all existing nginx processes first, then start one clean instance (avoid stale pid files and duplicate workers)
Get-Process -Name nginx -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Seconds 1
Write-Host 'Starting nginx'
$nginxCmd = '"' + $nginx + '" -p "' + $nginxDir + '"'
Start-Process -FilePath 'cmd.exe' -ArgumentList @('/c', ('cd /d "' + $nginxDir + '" && ' + $nginxCmd)) -WorkingDirectory $nginxDir -WindowStyle Normal
Write-Host 'Done. Open http://localhost/ (LAN peers: http://<this-machine-ip>/)'
