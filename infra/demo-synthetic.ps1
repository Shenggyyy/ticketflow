# Create a small catalog through the actual ADMIN API; never writes raw SQL or real data.
param(
    [uri]$BaseUrl = 'http://127.0.0.1:8080',
    [System.Management.Automation.PSCredential]$Credential
)
$ErrorActionPreference = 'Stop'
if (-not $BaseUrl.IsAbsoluteUri -or -not $BaseUrl.IsLoopback -or $BaseUrl.Scheme -notin @('http','https')) { throw 'Use an explicit loopback demo API URL.' }
if (-not $Credential) { $Credential = Get-Credential -Message 'Local synthetic ADMIN account' }
$taskApi = $BaseUrl.AbsoluteUri.TrimEnd('/') + '/api/v1'
$taskCsrf = Invoke-RestMethod "$taskApi/auth/csrf" -SessionVariable taskSession
$taskGrant = Invoke-RestMethod "$taskApi/auth/login" -Method Post -WebSession $taskSession -ContentType 'application/json' -Headers @{ $taskCsrf.headerName = $taskCsrf.token } -Body (@{ email=$Credential.UserName; password=$Credential.GetNetworkCredential().Password } | ConvertTo-Json)
if ($taskGrant.user.role -ne 'ADMIN') { throw 'An ADMIN account is required.' }
$taskHeaders = @{ Authorization = 'Bearer ' + $taskGrant.accessToken }
function New-DemoResource([string]$Path, [object]$Body) {
    $taskArguments = @{ Uri="$taskApi/admin$Path"; Method='Post'; Headers=$taskHeaders; ContentType='application/json' }
    if ($null -ne $Body) { $taskArguments.Body = $Body | ConvertTo-Json -Depth 8 }
    Invoke-RestMethod @taskArguments
}
try {
    $taskVenue = New-DemoResource '/venues' @{ name='Synthetic Demo Hall'; address='Demo only'; timezone='Asia/Shanghai' }
    $taskSection = New-DemoResource "/venues/$($taskVenue.id)/sections" @{ name='Stalls'; displayOrder=0 }
    $taskSeats = @(1..8 | ForEach-Object { @{ rowLabel='A'; seatNumber="$_"; positionInRow=$_; blockKey='main'; xCoordinate=($_-1)*50; yCoordinate=0; enabled=$true } })
    $null = New-DemoResource "/sections/$($taskSection.id)/seats" @{ seats=$taskSeats }
    $taskEvent = New-DemoResource '/events' @{ name='Synthetic Demo Night'; description='Local synthetic fixture. No real event or funds.'; category='MUSIC' }
    $taskNow = [DateTimeOffset]::UtcNow
    $taskShow = New-DemoResource "/events/$($taskEvent.id)/sessions" @{ venueId=$taskVenue.id; startTime=$taskNow.AddDays(1).ToString('o'); salesStartTime=$taskNow.AddMinutes(-1).ToString('o'); salesEndTime=$taskNow.AddHours(1).ToString('o'); timezone='Asia/Shanghai' }
    $null = New-DemoResource "/sessions/$($taskShow.id)/price-tiers" @{ name='Standard'; amountMinor=12800; currency='CNY'; sectionIds=@($taskSection.id) }
    $null = New-DemoResource "/sessions/$($taskShow.id)/publish" $null
    [pscustomobject]@{ eventId=$taskEvent.id; sessionId=$taskShow.id; venueId=$taskVenue.id; seats=8; price='CNY 128.00' }
} finally {
    $taskCsrf = Invoke-RestMethod "$taskApi/auth/csrf" -WebSession $taskSession
    $null = Invoke-RestMethod "$taskApi/auth/logout" -Method Post -WebSession $taskSession -Headers @{ $taskCsrf.headerName = $taskCsrf.token }
    $taskGrant = $null; $taskHeaders = $null
}
