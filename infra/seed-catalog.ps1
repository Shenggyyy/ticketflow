#requires -Version 7.0
# Publish the local showcase through the ADMIN API, keeping past sessions and issued tickets intact.
param(
    [uri]$BaseUrl = 'http://127.0.0.1:8080',
    [pscredential]$Credential
)
$ErrorActionPreference = 'Stop'
if (-not $BaseUrl.IsAbsoluteUri -or -not $BaseUrl.IsLoopback -or $BaseUrl.Scheme -notin 'http','https' -or
    $BaseUrl.UserInfo -or $BaseUrl.Query -or $BaseUrl.Fragment -or $BaseUrl.AbsolutePath -ne '/') {
    throw 'Supply a loopback demo origin only.'
}
$shows = Get-Content -LiteralPath (Join-Path $PSScriptRoot '../frontend/src/catalog-shows.json') -Raw -Encoding utf8 | ConvertFrom-Json
foreach ($item in $shows) {
    if (-not $item.name -or -not $item.description -or -not $item.category -or -not $item.venue -or
        $item.dayOffset -lt 1 -or $item.hour -notin (0..23) -or $item.minute -notin (0..59) -or $item.priceYuan -le 0) {
        throw 'Invalid showcase entry.'
    }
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

function Invoke-CatalogAdmin([string]$Method, [string]$Path, [hashtable]$Data) {
    $request = @{ Uri = "$api/admin/$Path"; Method = $Method; Authentication = 'Bearer'
        Token = $access; AllowUnencryptedAuthentication = $true; ContentType = $json }
    if ($Data) { $request.Body = $Data | ConvertTo-Json -Depth 5 }
    $result = Invoke-RestMethod @request @localRequest
    return $result
}

function Get-CatalogPages([string]$Resource) {
    $page = 0
    do {
        $items = @(Invoke-CatalogAdmin Get "${Resource}?page=$page&size=100")
        $items
        $page++
    } while ($items.Count -eq 100)
}

$csrf = Invoke-RestMethod "$api/auth/csrf" @localRequest -SessionVariable session
$grant = Invoke-RestMethod "$api/auth/login" @localRequest -Method Post -WebSession $session `
    -ContentType $json -Headers @{ $csrf.headerName = $csrf.token } `
    -Body (@{ email = $Credential.UserName; password = $Credential.GetNetworkCredential().Password } | ConvertTo-Json)
try {
    if ($grant.user.role -ne 'ADMIN') { throw 'An ADMIN account is required.' }
    $access = ConvertTo-SecureString $grant.accessToken -AsPlainText -Force
    $zone = 'Asia/Shanghai'
    $now = [DateTimeOffset]::UtcNow
    $today = [TimeZoneInfo]::ConvertTimeBySystemTimeZoneId($now, $zone)
    $events = @(Get-CatalogPages 'events')
    $address = 'TicketFlow showcase · 演示场馆'
    $venues = @(Get-CatalogPages 'venues' | Where-Object { $_.address -ceq $address -and $_.timezone -eq $zone })

    foreach ($item in $shows) {
        $event = $events | Where-Object name -CEQ $item.name | Select-Object -First 1
        if ($event -and ($event.description -cne $item.description -or $event.category -cne $item.category -or $event.posterUrl)) {
            Write-Warning "Skipping unrelated event with the same name: $($item.name)"
            continue
        }
        if (-not $event) {
            $event = Invoke-CatalogAdmin Post 'events' @{ name = $item.name; description = $item.description; category = $item.category }
            $events += $event
        }
        $sessions = @(Invoke-CatalogAdmin Get "events/$($event.id)/sessions")
        $active = $sessions | Where-Object { $_.status -eq 'PUBLISHED' -and [DateTimeOffset]$_.salesEndTime -gt $now } | Select-Object -First 1
        if ($active) {
            [pscustomobject]@{ eventId = $event.id; sessionId = $active.id; name = $item.name; result = 'Existing' }
            continue
        }

        # Only create or resume the dedicated demo venue, never edit another venue with the same name.
        $venue = $venues | Where-Object name -CEQ $item.venue | Select-Object -First 1
        if (-not $venue) {
            $venue = Invoke-CatalogAdmin Post 'venues' @{ name = $item.venue; address = $address; timezone = $zone }
            $venues += $venue
        }
        $layout = Invoke-CatalogAdmin Get "venues/$($venue.id)/layout"
        $section = $layout.sections | Select-Object -First 1
        if (-not $section) {
            $section = Invoke-CatalogAdmin Post "venues/$($venue.id)/sections" @{ name = '池座'; displayOrder = 0 }
        }
        if ($layout.sections.Count -gt 1 -or $section.name -cne '池座' -or $section.seats.Count -notin 0,24) {
            throw "Unexpected showcase layout for venue $($venue.id)."
        }
        if (-not $section.seats.Count) {
            $seats = foreach ($row in 0..2) {
                foreach ($number in 1..8) {
                    $right = $number -gt 4
                    @{ rowLabel = [string][char](65 + $row); seatNumber = "$number"; positionInRow = $number
                        blockKey = $right ? 'right' : 'left'; enabled = $true
                        xCoordinate = ($number - 1 + [int]$right) * 56; yCoordinate = $row * 64 }
                }
            }
            $null = Invoke-CatalogAdmin Post "sections/$($section.id)/seats" @{ seats = $seats }
        }

        $localTime = $today.Date.AddDays($item.dayOffset).AddHours($item.hour).AddMinutes($item.minute)
        $start = [DateTimeOffset]::new($localTime, $today.Offset)
        $show = $sessions | Where-Object { $_.status -eq 'DRAFT' -and $_.venueId -eq $venue.id -and
            [DateTimeOffset]$_.startTime -eq $start } | Select-Object -First 1
        if (-not $show) {
            $show = Invoke-CatalogAdmin Post "events/$($event.id)/sessions" @{
                venueId = $venue.id; timezone = $zone; startTime = $start.ToString('o')
                salesStartTime = $now.AddMinutes(-1).ToString('o'); salesEndTime = $start.AddMinutes(-15).ToString('o')
            }
        }
        $prices = @(Invoke-CatalogAdmin Get "sessions/$($show.id)/price-tiers")
        $amount = [long]$item.priceYuan * 100
        if (-not $prices.Count) {
            $null = Invoke-CatalogAdmin Post "sessions/$($show.id)/price-tiers" @{
                name = '标准票'; amountMinor = $amount; currency = 'CNY'; sectionIds = @($section.id)
            }
        } elseif ($prices.Count -ne 1 -or $prices[0].amountMinor -ne "$amount" -or $prices[0].sectionIds -notcontains $section.id) {
            throw "Unexpected pricing for draft session $($show.id)."
        }
        $null = Invoke-CatalogAdmin Post "sessions/$($show.id)/publish"
        [pscustomobject]@{ eventId = $event.id; sessionId = $show.id; name = $item.name; result = 'Published' }
    }
} finally {
    $grant = $null
    $access = $null
    $csrf = Invoke-RestMethod "$api/auth/csrf" @localRequest -WebSession $session
    $null = Invoke-RestMethod "$api/auth/logout" @localRequest -Method Post -WebSession $session -Headers @{ $csrf.headerName = $csrf.token }
}
