#Requires -Version 7.0
param([int]$Port = 18083)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path $PSScriptRoot -Parent
$project = 'polyverse-ticks-test-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$composeArgs = @('compose', '--env-file', '.env.example', '-p', $project)
$baseUrl = "http://127.0.0.1:$Port"
$firstWorld = '10000000-0000-0000-0000-000000000001'
$secondWorld = '10000000-0000-0000-0000-000000000002'
$oldPort = $env:WORLD_PORT
$oldDeployment = $env:POLYVERSE_DEPLOYMENT
$oldLease = $env:TICK_LEASE_MS
$env:WORLD_PORT = "$Port"
$env:POLYVERSE_DEPLOYMENT = $project
$env:TICK_LEASE_MS = '4000'

function Invoke-Compose {
    docker @composeArgs @args
    if ($LASTEXITCODE -ne 0) { throw "Docker Compose failed with exit code $LASTEXITCODE" }
}

function Assert-That([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
}

function Wait-ForWorldService {
    $timeout = [Diagnostics.Stopwatch]::StartNew()
    while ($timeout.Elapsed.TotalSeconds -lt 45) {
        try {
            $health = Invoke-RestMethod "$baseUrl/actuator/health" -TimeoutSec 2
            if ($health.status -eq 'UP') { return }
        } catch {
            Start-Sleep -Milliseconds 300
        }
    }
    throw 'World service did not become healthy'
}

function Send-Result($Job, [long]$Grain) {
    Invoke-WebRequest "$baseUrl/internal/tick-jobs/$($Job.id)/result" -Method Put `
        -Headers @{ 'X-Lease-Token' = $Job.leaseToken } -ContentType 'application/json' `
        -Body (@{ grainProduced = $Grain } | ConvertTo-Json) -SkipHttpErrorCheck -TimeoutSec 5
}

Push-Location $repoRoot
try {
    # Start only the world service so the HTTP tests control which worker has the lease.
    Invoke-Compose up -d --no-build world
    Wait-ForWorldService
    Invoke-Compose exec -T postgres psql -U postgres -d world -v ON_ERROR_STOP=1 -c `
        "UPDATE worlds SET next_tick_at = CASE WHEN id = '$firstWorld' THEN now() ELSE now() + interval '1 hour' END;"

    $farm = Invoke-RestMethod "$baseUrl/worlds/$firstWorld/farms" -Method Post
    Assert-That ($farm.id -is [string] -and $farm.grainPerTick -eq 5) 'Expected the existing farm JSON format'
    $claims = 1..2 | ForEach-Object {
        Start-ThreadJob -ArgumentList "$baseUrl/internal/tick-jobs/claim" -ScriptBlock {
            param($claimUrl)
            $response = Invoke-WebRequest $claimUrl -Method Post -SkipHttpErrorCheck -TimeoutSec 10
            [pscustomobject]@{ Status = $response.StatusCode; Content = $response.Content }
        }
    }
    try {
        $responses = @($claims | Receive-Job -Wait -ErrorAction Stop)
    } finally {
        $claims | Remove-Job -Force
    }
    Assert-That (($responses.Status | Sort-Object) -join ',' -eq '200,204') 'Exactly one claimant should get the lease'
    $firstJob = ($responses | Where-Object Status -eq 200).Content | ConvertFrom-Json
    Assert-That ($firstJob.worldId -eq $firstWorld -and $firstJob.tickNumber -eq 1) 'Unexpected first job'
    Assert-That ($firstJob.farmRates.Count -eq 1 -and $firstJob.farmRates[0] -eq 5) 'Unexpected first snapshot'

    $renewal = Invoke-RestMethod "$baseUrl/internal/tick-jobs/$($firstJob.id)/heartbeat" -Method Post `
        -Headers @{ 'X-Lease-Token' = $firstJob.leaseToken }
    Assert-That ([datetimeoffset]$renewal.leaseExpiresAt -gt [datetimeoffset]$firstJob.leaseExpiresAt) 'Heartbeat did not extend the lease'
    $null = Invoke-RestMethod "$baseUrl/worlds/$firstWorld/farms" -Method Post
    $null = Invoke-RestMethod "$baseUrl/worlds/$secondWorld/farms" -Method Post

    $elapsed = [Diagnostics.Stopwatch]::StartNew()
    $empty = Invoke-WebRequest "$baseUrl/internal/tick-jobs/claim?waitMs=200" -Method Post -TimeoutSec 5
    Assert-That ($empty.StatusCode -eq 204 -and $elapsed.ElapsedMilliseconds -ge 180) 'Empty long poll returned too early'
    $secondJob = Invoke-RestMethod "$baseUrl/internal/tick-jobs/claim?waitMs=10000" -Method Post -TimeoutSec 15
    Assert-That ($secondJob.id -eq $firstJob.id -and $secondJob.leaseToken -ne $firstJob.leaseToken) 'Expired job was not reassigned'
    Assert-That ($secondJob.farmRates.Count -eq 1 -and $secondJob.farmRates[0] -eq 5) 'Reassigned job changed its snapshot'
    Assert-That ((Send-Result $secondJob -1).StatusCode -eq 400) 'A negative grain amount was accepted'
    $missingGrain = Invoke-WebRequest "$baseUrl/internal/tick-jobs/$($secondJob.id)/result" -Method Put `
        -Headers @{ 'X-Lease-Token' = $secondJob.leaseToken } -ContentType 'application/json' `
        -Body '{}' -SkipHttpErrorCheck -TimeoutSec 5
    Assert-That ($missingGrain.StatusCode -eq 400) 'A result with no grain amount was accepted'
    Assert-That ((Send-Result $firstJob 5).StatusCode -eq 409) 'Expired token could submit a result'
    $accepted = Send-Result $secondJob 5
    Assert-That ($accepted.StatusCode -eq 200) 'Current token could not submit a result'
    $result = $accepted.Content | ConvertFrom-Json
    Assert-That ($result.worldId -eq $firstWorld -and $result.tickNumber -eq 1 -and $result.grainProduced -eq 5) 'Expected the existing tick result JSON format'
    Assert-That ((Send-Result $secondJob 5).StatusCode -eq 200) 'Retry could not confirm the saved result'
    Assert-That ((Send-Result $secondJob 10).StatusCode -eq 409) 'Retry with a changed result was accepted'
    $state = Invoke-RestMethod "$baseUrl/worlds/$firstWorld"
    Assert-That ($state.completedTick -eq 1 -and $state.grain -eq 5 -and $state.farms.Count -eq 2) 'Expected one completed tick and five grain'
    Write-Output 'Verified claim contention, heartbeat, long polling, reassignment, and idempotent completion.'

    Invoke-Compose exec -T postgres psql -U postgres -d world -v ON_ERROR_STOP=1 -c `
        "UPDATE worlds SET next_tick_at = now() WHERE id = '$secondWorld';"
    Invoke-Compose up -d --no-build --scale tick-worker=2 tick-worker
    $deadline = [Diagnostics.Stopwatch]::StartNew()
    do {
        Start-Sleep -Milliseconds 250
        $first = Invoke-RestMethod "$baseUrl/worlds/$firstWorld"
        $second = Invoke-RestMethod "$baseUrl/worlds/$secondWorld"
    } until (($first.completedTick -ge 3 -and $second.completedTick -ge 1) -or $deadline.Elapsed.TotalSeconds -ge 20)
    Assert-That ($first.completedTick -ge 3 -and $second.completedTick -ge 1) 'Go workers did not advance both worlds'
    Assert-That ($first.grain -eq (5 + 10 * ($first.completedTick - 1))) 'Incorrect first-world grain total'
    Assert-That ($second.grain -eq (5 * $second.completedTick)) 'Incorrect second-world grain total'
    Write-Output 'Verified that two Go workers advance independent worlds.'

    Invoke-Compose down
    Invoke-Compose up -d --no-build world
    Wait-ForWorldService
    $persisted = Invoke-RestMethod "$baseUrl/worlds/$firstWorld"
    Assert-That ($persisted.completedTick -ge $first.completedTick -and $persisted.farms.Count -eq 2) 'World data did not survive recreation'
    Assert-That ($persisted.grain -eq (5 + 10 * ($persisted.completedTick - 1))) 'The persisted grain total is incorrect'
    Write-Output 'Verified persistence after recreating the Compose containers.'
} catch {
    $testFailure = $_
    try {
        Invoke-Compose logs --tail 100 postgres world tick-worker
    } catch {
        Write-Warning "Could not collect test container logs: $_"
    }
    throw $testFailure
} finally {
    try {
        Invoke-Compose down --volumes
    } finally {
        Pop-Location
        $env:WORLD_PORT = $oldPort
        $env:POLYVERSE_DEPLOYMENT = $oldDeployment
        $env:TICK_LEASE_MS = $oldLease
    }
}
