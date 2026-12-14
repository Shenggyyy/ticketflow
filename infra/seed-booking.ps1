#requires -Version 7.0
# Each run publishes a fresh synthetic weekend through the loopback ADMIN API.
param(
    [uri]$BaseUrl = 'http://127.0.0.1:8080',
    [pscredential]$Credential
)
$ErrorActionPreference = 'Stop'
if (-not $BaseUrl.IsAbsoluteUri -or -not $BaseUrl.IsLoopback -or $BaseUrl.Scheme -notin 'http','https' -or
    $BaseUrl.UserInfo -or $BaseUrl.Query -or $BaseUrl.Fragment -or $BaseUrl.AbsolutePath -ne '/') {
    throw 'Supply a loopback demo origin only.'
}
if (-not $Credential) {
    if ($env:ADMIN_BOOTSTRAP_EMAIL -and $env:ADMIN_BOOTSTRAP_PASSWORD) {
        $password = ConvertTo-SecureString $env:ADMIN_BOOTSTRAP_PASSWORD -AsPlainText -Force
        $Credential = [pscredential]::new($env:ADMIN_BOOTSTRAP_EMAIL, $password)
    } else {
        $Credential = Get-Credential -Message 'Local synthetic ADMIN account'
    }
}
$api = $BaseUrl.AbsoluteUri + 'api/v1'
$localRequest = @{ NoProxy = $true; MaximumRedirection = 0 }
$json = 'application/json; charset=utf-8'
$csrf = Invoke-RestMethod "$api/auth/csrf" @localRequest -SessionVariable session
$grant = Invoke-RestMethod "$api/auth/login" @localRequest -Method Post -WebSession $session `
    -ContentType $json -Headers @{ $csrf.headerName = $csrf.token } `
    -Body (@{ email = $Credential.UserName; password = $Credential.GetNetworkCredential().Password } | ConvertTo-Json)

function New-BookingResource([string]$Path, [hashtable]$Data) {
    $request = @{ Uri = "$api/admin/$Path"; Method = 'Post'; Authentication = 'Bearer'
        Token = $access; AllowUnencryptedAuthentication = $true; ContentType = $json }
    if ($Data) { $request.Body = $Data | ConvertTo-Json -Depth 5 }
    Invoke-RestMethod @request @localRequest
}

try {
    if ($grant.user.role -ne 'ADMIN') { throw 'An ADMIN account is required.' }
    $access = ConvertTo-SecureString $grant.accessToken -AsPlainText -Force
    $zone = 'Asia/Shanghai'
    $now = [DateTimeOffset]::UtcNow
    $today = [TimeZoneInfo]::ConvertTimeBySystemTimeZoneId($now, $zone)
    $saturday = $today.AddDays(6 - [int]$today.DayOfWeek).Date.AddHours(19).AddMinutes(30)
    $firstShow = [DateTimeOffset]::new($saturday, $today.Offset)
    if ($firstShow -le $today.AddMinutes(30)) { $firstShow = $firstShow.AddDays(7) }
    foreach ($name in '星河 / Starlight', '海风 / Sea Breeze') {
        $venue = New-BookingResource 'venues' @{ name = "$name Hall"; address = 'Demo only'; timezone = $zone }
        $tiers = foreach ($row in 'A','B') {
            $standard = $row -eq 'A'
            $section = New-BookingResource "venues/$($venue.id)/sections" @{
                name = "${row}区"; displayOrder = $standard ? 0 : 1
            }
            $width = $standard ? 4 : 2
            $seats = foreach ($number in 1..(2 * $width)) {
                # Consecutive positions on opposite sides of the aisle are not adjacent.
                $right = $number -gt $width
                @{ rowLabel = $row; seatNumber = "$number"; positionInRow = $number
                    blockKey = $right ? 'right' : 'left'; enabled = $true
                    xCoordinate = ($number - 1 + [int]$right + 4 - $width) * 50
                    yCoordinate = $standard ? 80 : 0 }
            }
            $null = New-BookingResource "sections/$($section.id)/seats" @{ seats = $seats }
            @{ name = $standard ? 'Standard' : 'Premium'; amountMinor = $standard ? 12000 : 20000
                currency = 'CNY'; sectionIds = @($section.id) }
        }
        $event = New-BookingResource 'events' @{
            name = $name; category = 'MUSIC'; description = '周末音乐会演示场。Synthetic weekend concert.'
        }
        foreach ($start in $firstShow, $firstShow.AddDays(1)) {
            $show = New-BookingResource "events/$($event.id)/sessions" @{
                venueId = $venue.id; timezone = $zone; startTime = $start.ToString('o')
                salesStartTime = $now.AddMinutes(-1).ToString('o'); salesEndTime = $start.AddMinutes(-15).ToString('o')
            }
            foreach ($tier in $tiers) { $null = New-BookingResource "sessions/$($show.id)/price-tiers" $tier }
            $null = New-BookingResource "sessions/$($show.id)/publish"
            [pscustomobject]@{ eventId = $event.id; sessionId = $show.id; name = $name
                startTime = $start.ToString('o'); venueId = $venue.id }
        }
    }
} finally {
    $grant = $null
    $access = $null
    $csrf = Invoke-RestMethod "$api/auth/csrf" @localRequest -WebSession $session
    $null = Invoke-RestMethod "$api/auth/logout" @localRequest -Method Post -WebSession $session -Headers @{ $csrf.headerName = $csrf.token }
}
