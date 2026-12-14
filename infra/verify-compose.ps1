# Requires PowerShell 7, Docker Compose and a previously built target/ticketflow.jar.
# All containers and volumes belong to a fresh, synthetic verification project.
param([switch]$Demo)
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot
$taskProject = 'ticketflow-m0-' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
$taskEnvFile = Join-Path $taskRoot "target/$taskProject.env"
$taskComposeArgs = @('--project-name', $taskProject, '--env-file', $taskEnvFile, '-f', (Join-Path $PSScriptRoot 'compose.yml'))
$taskDatabaseSecret = [Guid]::NewGuid().ToString('N')
$taskRedisSecret = [Guid]::NewGuid().ToString('N')
$taskRootSecret = [Guid]::NewGuid().ToString('N')
$taskJwtSecret = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$taskTicketSecret = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))

function Invoke-Compose {
    & docker compose @taskComposeArgs @args
    if ($LASTEXITCODE -ne 0) { throw "Compose command failed: $($args[0])" }
}

if (-not (Test-Path -LiteralPath (Join-Path $taskRoot 'target/ticketflow.jar'))) {
    throw 'Build target/ticketflow.jar before running this verification.'
}
$taskExistingVolumes = & docker volume ls --quiet --filter "label=com.docker.compose.project=$taskProject"
if ($LASTEXITCODE -ne 0 -or $taskExistingVolumes) { throw 'Fresh verification project check failed.' }

$taskListeners = 1..4 | ForEach-Object {
    $taskListener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
    $taskListener.Start()
    $taskListener
}
$taskPorts = @($taskListeners | ForEach-Object { $_.LocalEndpoint.Port })
$taskListeners | ForEach-Object { $_.Stop() }
[System.IO.File]::WriteAllText($taskEnvFile, @"
DB_NAME=ticketflow
DB_USERNAME=ticketflow
DB_PASSWORD=$taskDatabaseSecret
MYSQL_ROOT_PASSWORD=$taskRootSecret
REDIS_PASSWORD=$taskRedisSecret
JWT_KEY=$taskJwtSecret
TICKET_CREDENTIAL_KEY=$taskTicketSecret
DB_PORT=$($taskPorts[0])
REDIS_PORT=$($taskPorts[1])
PORT=$($taskPorts[2])
ADMIN_BOOTSTRAP_ENABLED=$($Demo.IsPresent.ToString().ToLowerInvariant())
ADMIN_BOOTSTRAP_EMAIL=admin@synthetic.invalid
ADMIN_BOOTSTRAP_PASSWORD=$taskRootSecret
ALLOWED_ORIGINS=http://127.0.0.1:$($taskPorts[3])
"@, [System.Text.UTF8Encoding]::new($false))

try {
    Invoke-Compose config --quiet
    Invoke-Compose up --build --detach --wait --wait-timeout 180
    $taskHealth = Invoke-RestMethod "http://127.0.0.1:$($taskPorts[2])/actuator/health"
    if ($taskHealth.status -ne 'UP' -or $taskHealth.components) { throw 'Unexpected health response.' }

    if ($Demo) {
        $taskDemoCredential = [System.Management.Automation.PSCredential]::new('admin@synthetic.invalid', (ConvertTo-SecureString $taskRootSecret -AsPlainText -Force))
        & (Join-Path $PSScriptRoot 'demo-synthetic.ps1') -BaseUrl "http://127.0.0.1:$($taskPorts[2])" -Credential $taskDemoCredential
        $taskPreviousEnvironment = @{}
        foreach ($taskName in @('TICKETFLOW_BACKEND_URL','TICKETFLOW_DEMO_URL','TICKETFLOW_DEMO_ADMIN_EMAIL','TICKETFLOW_DEMO_ADMIN_PASSWORD')) {
            $taskPreviousEnvironment[$taskName] = [Environment]::GetEnvironmentVariable($taskName, 'Process')
        }
        $env:TICKETFLOW_BACKEND_URL = "http://127.0.0.1:$($taskPorts[2])"
        $env:TICKETFLOW_DEMO_URL = "http://127.0.0.1:$($taskPorts[3])"
        $env:TICKETFLOW_DEMO_ADMIN_EMAIL = 'admin@synthetic.invalid'
        $env:TICKETFLOW_DEMO_ADMIN_PASSWORD = $taskRootSecret
        $taskStartArguments = @{
            FilePath = (Get-Command node).Source
            ArgumentList = @('node_modules/vite/bin/vite.js', '--host', '127.0.0.1', '--port', "$($taskPorts[3])", '--strictPort')
            WorkingDirectory = (Join-Path $taskRoot 'frontend')
            PassThru = $true
            RedirectStandardOutput = (Join-Path $taskRoot "target/$taskProject-vite.log")
            RedirectStandardError = (Join-Path $taskRoot "target/$taskProject-vite-error.log")
        }
        if ($IsWindows) { $taskStartArguments.WindowStyle = 'Hidden' }
        $taskVite = Start-Process @taskStartArguments
        $taskReady = $false
        for ($taskTry = 0; $taskTry -lt 30; $taskTry++) {
            try { $null = Invoke-WebRequest $env:TICKETFLOW_DEMO_URL; $taskReady = $true; break } catch { Start-Sleep -Milliseconds 500 }
        }
        if (-not $taskReady) { throw 'Frontend did not start.' }
        Push-Location (Join-Path $taskRoot 'frontend')
        try {
            # Keep independent suites inside the real default authentication budget.
            # Restart only this helper's app between groups; never weaken production limits.
            & pnpm test:browser booking.spec.ts
            if ($LASTEXITCODE -ne 0) { throw 'Real consumer browser demo failed.' }
            Invoke-Compose restart app
            Invoke-Compose up --detach --wait --wait-timeout 180
            $catalogScript = Join-Path $PSScriptRoot 'seed-catalog.ps1'
            $published = @(& $catalogScript -BaseUrl $env:TICKETFLOW_BACKEND_URL -Credential $taskDemoCredential)
            $repeat = @(& $catalogScript -BaseUrl $env:TICKETFLOW_BACKEND_URL -Credential $taskDemoCredential)
            if ($published.Count -ne 10 -or ($published.result -ne 'Published') -or ($repeat.result -ne 'Existing') -or
                (Compare-Object $published.sessionId $repeat.sessionId)) { throw 'Catalog seeding did not preserve the published sessions.' }
            $taskOtherBrowserSpecs = @(Get-ChildItem -LiteralPath 'browser' -Filter '*.spec.ts' | Where-Object { $_.Name -notin @('booking.spec.ts', 'assistant.spec.ts') } | ForEach-Object { "browser/$($_.Name)" })
            & pnpm test:browser @taskOtherBrowserSpecs
            if ($LASTEXITCODE -ne 0) { throw 'Real administration/catalog browser demo failed.' }
        } finally { Pop-Location }
    }

    Invoke-Compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -e "INSERT INTO platform_metadata (metadata_key, metadata_value) VALUES (\"persistence_probe\", \"preserved\")"'
    Invoke-Compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli SET persistence_probe preserved'
    Invoke-Compose restart mysql redis
    Invoke-Compose up --detach --wait --wait-timeout 180
    $taskMysqlResult = Invoke-Compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u "$MYSQL_USER" "$MYSQL_DATABASE" -Nse "SELECT metadata_value FROM platform_metadata WHERE metadata_key=\"persistence_probe\""'
    $taskRedisResult = Invoke-Compose exec -T redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli GET persistence_probe'
    if ($taskMysqlResult.Trim() -ne 'preserved' -or $taskRedisResult.Trim() -ne 'preserved') {
        throw 'Restart did not preserve the synthetic records.'
    }
    $taskHealth = Invoke-RestMethod "http://127.0.0.1:$($taskPorts[2])/actuator/health"
    if ($taskHealth.status -ne 'UP') { throw 'Application did not recover after the dependency restart.' }

    $taskAppId = Invoke-Compose ps --quiet app
    $taskUser = & docker inspect --format '{{.Config.User}}' $taskAppId
    if ($LASTEXITCODE -ne 0 -or $taskUser.Trim() -ne '10001:10001') { throw 'Runtime user check failed.' }
    Invoke-Compose exec -T app sh -c 'test ! -e /app/.local && test ! -e /app/AGENTS.md && test ! -e /app/.env && test ! -e /app/.git && test -f /app/app.jar'

    Write-Output 'PASSED: Compose health, MySQL/Redis restart persistence, recovery, non-root image and runtime file checks.'
} finally {
    if ($taskVite -and -not $taskVite.HasExited) { Stop-Process -Id $taskVite.Id }
    if ($taskPreviousEnvironment) {
        foreach ($taskName in $taskPreviousEnvironment.Keys) { [Environment]::SetEnvironmentVariable($taskName, $taskPreviousEnvironment[$taskName], 'Process') }
    }
    # Never address any other Compose project or an existing user volume.
    & docker compose @taskComposeArgs down --volumes --remove-orphans
    if ($LASTEXITCODE -ne 0) { Write-Warning "Cleanup failed for verification project $taskProject" }
    Remove-Item -LiteralPath $taskEnvFile -ErrorAction SilentlyContinue
}
