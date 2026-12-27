# Windows PowerShell 5.1 / pwsh. Only read Steam's jars. All game-side work happens
# in a fresh private directory. No game launcher, Workshop discovery or Steam SDK.
# The original cost-* probes have fixed budgets, independent of -BudgetMs/-Repeats.
# Invoke -Mode battle-bench for repeated, comparable solver runs.
# Invoke -Mode execution-check for the native action/selection and potion safety checks.
# UI fallback for a separate integration test: use a disposable Windows profile
# with a separate game installation and Steam Cloud disabled for that profile,
# then launch ModTheSpire with --mods basemod,sts1-battle-solver --skip-intro.
# Never use an existing player profile as a temporary benchmark directory.
[CmdletBinding()]
param(
    [ValidateSet('cost-normal','cost-all','cost-fork','cost-repeat','cost-slime','cost-world','battle-bench','guards','complex','field','midfight','catalog','belt','execution-check')]
    [string]$Mode = 'battle-bench',
    [ValidateRange(300, 600000)][int]$BudgetMs = 1500,
    [ValidateRange(0, 1000000)][int]$Nodes = 0,
    [ValidateRange(0, 1000000000)][int]$SeedOffset = 0,
    [ValidateRange(0, 10000000)][int]$SeedStep = 0,
    [ValidateRange(1, 100)][int]$Repeats = 3,
    [ValidateRange(10, 7200)][int]$TimeoutSeconds = 300,
    [string]$SteamDir = "${env:ProgramFiles(x86)}\Steam",
    [string]$GameDir = "$SteamDir\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir = "$SteamDir\steamapps\workshop\content\646570",
    [ValidateSet('v030','v020')][string]$Baseline='v030',
    [ValidatePattern('^[a-z0-9-]+$')][string]$Only,
    [switch]$Trace,
    [switch]$ExactAttrition,
    [switch]$Audit,
    [ValidatePattern('^[a-zA-Z0-9,;-]+$')][string]$AuditGroups,
    [string]$Against,
    [switch]$CheckResume,
    [switch]$TimedResume,
    [switch]$CoreHoldout,
    [switch]$Allocations,
    [switch]$Flight,
    [switch]$EdgeAudit,
    [ValidateRange(1,5000000)][int]$PauseCandidate,
    [ValidateRange(1,1000)][int]$PauseMillis=90,
    [switch]$Strict,
    [switch]$RequireWin,
    [switch]$ContinueNoWin,
    [switch]$VaryDecks,
    [ValidateRange(1,1000)][int]$SliceMs=40,
    [switch]$RawSpine,
    [ValidateRange(1,8192)][int]$PhaseWidth,
    [ValidateRange(1,10000)][int]$PhaseSafety,
    [ValidateRange(1,60000)][int]$PhaseMs,
    [string]$SolverJar,
    [string]$Report
)
$ErrorActionPreference='Stop'
if (!$SolverJar) { $SolverJar=Join-Path $PSScriptRoot 'dist\STS1-Solver.jar' }
$java = Join-Path $GameDir 'jre\bin\java.exe'
$javac = (Get-Command javac.exe).Source
if ($Flight) { $java=(Get-Command java.exe).Source }
$deps = @(
    (Join-Path $GameDir 'desktop-1.0.jar')
    (Join-Path $WorkshopDir '1605060445\ModTheSpire.jar')
    (Join-Path $WorkshopDir '1605833019\BaseMod.jar')
)
foreach ($f in @($java,$SolverJar)+$deps) {
    if (!(Test-Path -LiteralPath $f -PathType Leaf)) { throw "Missing $f" }
}
$Mode = $Mode.ToLowerInvariant()
# Paired protocols and their archived CSV/JSON comparison jobs rank raw HP.
# An unpaired audit with no reference still exercises the installed defaults.
$referenceFire = $Mode -in @('complex','battle-bench') -and
    (!$Audit -or $TimedResume -or $Against -or $AuditGroups)
if ($ExactAttrition -and $Mode -ne 'execution-check') { throw 'ExactAttrition requires execution-check' }
if ($Mode -eq 'execution-check' -and ($Audit -or $AuditGroups -or $Only)) {
    throw 'execution-check runs fixed integration checks, without benchmark or audit options'
}
if ($Mode -eq 'belt' -and ((!$Audit -and ($Only -or $Trace)) -or $CheckResume -or $Baseline -ne 'v030' -or
        $VaryDecks -or $ContinueNoWin -or $RawSpine -or $PhaseMs -or $PhaseWidth -or $PhaseSafety)) {
    throw 'belt runs eight fixed SMART scenarios with v030, or -Audit for verification. Only -Audit supports -Only or -Trace.'
}
$scenarios = if ($Only) { 1 } elseif ($Mode -eq 'belt') { 8 } elseif ($Mode -in @('guards','complex','catalog')) { 10 } elseif ($Mode -in @('field','midfight')) { 17 } else { 16 }
if (($CheckResume -or $Strict -or $Against -or $RequireWin) -and !$Audit) { throw '-CheckResume, -Strict, -RequireWin and -Against require -Audit' }
if ($VaryDecks -and $Mode -notin @('field','midfight')) { throw '-VaryDecks requires field or midfight' }
if ($Audit -and $Mode -like 'cost-*') { throw '-Audit requires a battle benchmark' }
if ($Against -and !(Test-Path -LiteralPath $Against -PathType Leaf)) { throw "Missing reference: $Against" }
if ($AuditGroups -and (!$Audit -or $Mode -ne 'battle-bench' -or !$Report -or $Trace -or
        $Only -or $CheckResume -or $Against -or $RequireWin -or $VaryDecks -or $ContinueNoWin)) {
    throw 'AuditGroups is only for a plain audit run with a report directory'
}
if ($Strict -and $Mode -ne 'complex') { throw 'Strict planner coverage applies only to -Mode complex' }
$runDir = if ($Mode -eq 'execution-check') { 'build\execution-check\' } else { 'build\bench\' }
$work = Join-Path $PSScriptRoot ($runDir + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8))
$private = Join-Path $work 'home'
$temp = Join-Path $work 'tmp'
$log = Join-Path $private 'sts1-battle-solver\solver.log'
New-Item -ItemType Directory -Path $private,$temp | Out-Null
Copy-Item -LiteralPath $SolverJar -Destination "$work\solver.jar"
$solverHash=(Get-FileHash -LiteralPath "$work\solver.jar" -Algorithm SHA256).Hash
$classpath = (@($work,"$work\solver.jar")+$deps) -join ';'
Write-Host "Harness directory $work"
@{
    mode = $Mode
    baseline = $Baseline
    only = $Only
    trace = $Trace.IsPresent
    allocations = $Allocations.IsPresent
    flight = $Flight.IsPresent
    edgeAudit = $EdgeAudit.IsPresent
    pauseAt = $PauseCandidate
    pauseMs = $PauseMillis
    audit = $Audit.IsPresent
    referenceFire = $referenceFire
    groups = $AuditGroups
    against = $Against
    checkResume = $CheckResume.IsPresent
    strict = $Strict.IsPresent
    requireWin = $RequireWin.IsPresent
    continueNoWin = $ContinueNoWin.IsPresent
    varyDecks = $VaryDecks.IsPresent
    sliceMs = $SliceMs
    phaseMs = $PhaseMs
    phaseWidth = $PhaseWidth
    phaseSafety = $PhaseSafety
    rawSpine = $RawSpine.IsPresent
    exactAttrition = $ExactAttrition.IsPresent
    budgetMs = $BudgetMs
    nodeLimit = $Nodes
    seedOffset = $SeedOffset
    seedStep = $SeedStep
    repeats = $Repeats
    java = $java
    solver = (Resolve-Path -LiteralPath $SolverJar).ProviderPath
    solverSha256 = $solverHash
} | ConvertTo-Json | Set-Content -LiteralPath "$work\run.json" -Encoding UTF8
$entry = @(Join-Path $PSScriptRoot 'tools\bench\BenchBoot.java')
if ($Allocations) {
    $entry += Join-Path $PSScriptRoot 'tools\bench\AllocationProbe.java'
}
if ($Mode -eq 'cost-world') {
    $entry += Join-Path $PSScriptRoot 'tools\bench\WorldCostBench.java'
}
if ($CoreHoldout) {
    if (!$TimedResume -or $Mode -ne 'catalog') { throw 'CoreHoldout requires a timed catalog audit' }
    # Replace only the fixture provider in the isolated harness classpath.
    $entry += Join-Path $PSScriptRoot 'tools\holdout\CatalogBattles.java'
}
if ($TimedResume) {
    if (!$Audit -or $CheckResume -or $ContinueNoWin -or $AuditGroups -or $Mode -notin @('field','midfight','complex','catalog')) {
        throw 'TimedResume requires a standalone field/midfight/complex/catalog audit'
    }
    # Use exactly the same probe class ahead of both JARs. Solver classes
    # and scenario definitions still come from the selected binary.
    $entry += Join-Path $PSScriptRoot 'src\main\java\sts1solver\probe\BattleBench.java'
}
if ($Mode -eq 'belt' -or $referenceFire) {
    $entry += Join-Path $PSScriptRoot 'tools\bench\BeltBenchmark.java'
}
if ($Mode -eq 'execution-check') {
    $entry += Join-Path $PSScriptRoot 'tools\bench\ExecutionCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\MirrorCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\ForecastCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\InventoryCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\LiveProfileCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\OptionalBeltCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\AttritionOracle.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\NativeRegressionCheck.java'
    $entry += Join-Path $PSScriptRoot 'tests\Sentry3118.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\NativeOptimalityCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\DiscardOrderCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\NativeRoutePreview.java'
}
& $javac '-proc:none' '-source' '8' '-target' '8' '-encoding' 'UTF-8' -cp $classpath -d $work $entry
if ($LASTEXITCODE -ne 0) { throw 'Headless benchmark runner compilation failed' }
$argv = @('-Xms384m','-Xmx2048m','-Djava.awt.headless=true','-Dfile.encoding=UTF-8',
    "-Duser.home=$private","-Djava.io.tmpdir=$temp","-Dsts1bench.budgetMs=$BudgetMs",
    "-Dsts1bench.resume=$($CheckResume.IsPresent)","-Dsts1bench.sliceMs=$SliceMs",
    "-Dsts1solver.continueNoWin=$($ContinueNoWin.IsPresent)","-Dsts1bench.varyDecks=$($VaryDecks.IsPresent)",
    "-Dsts1bench.rawSpine=$($RawSpine.IsPresent)","-Dsts1bench.audit=$($Audit.IsPresent)","-Dsts1bench.baseline=$Baseline","-Dsts1bench.only=$Only","-Dsts1bench.trace=$($Trace.IsPresent)",
    "-Dsts1bench.repeats=$Repeats","-Dsts1bench.nodes=$Nodes","-Dsts1bench.seedOffset=$SeedOffset","-Dsts1bench.seedStep=$SeedStep",'-cp',$classpath,'BenchBoot',$Mode)
if ($PauseCandidate) {
    if (!$Audit -or !$TimedResume) { throw 'Scheduling fault test requires a timed audit' }
    $argv = @("-Dsts1bench.pauseAt=$PauseCandidate","-Dsts1bench.pauseMs=$PauseMillis") + $argv
}
if ($EdgeAudit) { $argv = @('-Dsts1solver.edgeAudit=true') + $argv }
if ($Flight) { $argv = @("-XX:FlightRecorderOptions=repository=$env:TEMP","-XX:StartFlightRecording=settings=$PSScriptRoot\tools\bench\solver.jfc,dumponexit=true,filename=$work\solver.jfr") + $argv }
if ($ExactAttrition) { $argv = @('-Dsts1bench.exactAttrition=true') + $argv }
if ($referenceFire) { $argv = @('-Dsts1bench.referenceFire=true') + $argv }
if ($Allocations) { $argv = @('-Dsts1bench.allocations=true') + $argv }
if ($TimedResume) { $argv = @('-Dsts1bench.timedResume=true') + $argv }
if ($AuditGroups) { $argv = @("-Dsts1bench.groups=$AuditGroups") + $argv }
if ($PhaseSafety) { $argv = @("-Dsts1bench.phaseSafety=$PhaseSafety") + $argv }
if ($PhaseWidth) { $argv = @("-Dsts1bench.phaseWidth=$PhaseWidth") + $argv }
if ($PhaseMs) { $argv = @("-Dsts1bench.phaseMs=$PhaseMs", "-Dsts1bench.phaseLimit=50000000") + $argv }
$argv = $argv | ForEach-Object { '"' + $_ + '"' }
$environment = @{USERPROFILE=$private; LOCALAPPDATA=$private; APPDATA=$private; TEMP=$temp; TMP=$temp}
$orig = @{}
try {
    foreach ($key in $environment.Keys) {
        $orig[$key]=[Environment]::GetEnvironmentVariable($key,'Process')
        [Environment]::SetEnvironmentVariable($key,$environment[$key],'Process')
    }
    $child = Start-Process -FilePath $java -WindowStyle Hidden -WorkingDirectory $work -PassThru -ArgumentList $argv -RedirectStandardOutput "$work\stdout.log" -RedirectStandardError "$work\stderr.log"
} finally {
    foreach ($key in $orig.Keys) { [Environment]::SetEnvironmentVariable($key,$orig[$key],'Process') }
}
try {
    $null=$child.Handle
    if (!$child.WaitForExit($TimeoutSeconds * 1000)) { throw "Timed out, see $work" }
    $child.WaitForExit()
    if (Test-Path -LiteralPath $log) {
        if ($Allocations) {
            Select-String -LiteralPath $log -Encoding UTF8 -Pattern ' INFO ALLOC ' | ForEach-Object { Write-Output $_.Line }
        }
        Select-String -LiteralPath $log -Encoding UTF8 -CaseSensitive -Pattern 'AUDIT DONE |BENCH |COST .*(: deck=|: profile:)|FORK |AUTOTEST (RESULT|DONE)' | ForEach-Object { Write-Output $_.Line }
    }
    if ($child.ExitCode -ne 0 -or !(Test-Path $log) -or !(Select-String -LiteralPath $log -Pattern 'HARNESS complete' -Quiet)) {
        Get-Content -LiteralPath "$work\stderr.log" -Tail 28
        throw "Benchmark failed (exit $($child.ExitCode)), see $work"
    }
    # The upstream CostProbe always prints "passed=1", even when FTUE, a
    # missing class or an uninitialized game service prevented all search.
    if ($Mode -eq 'execution-check') {
        $expected = @('discard-auto','discard-stop-queued','discard-stop-open','guarded-discard',
            'potion-replaced','potion-disabled','potion-duplicate','guarded-battle',
            'world-partial-install','world-interrupted-uninstall','shared-budget','phase-retry','passive-draw','native-optima','passive-inventory','discard-order','native-regressions',
            'live-profile','optional-belt','world-fingerprint')
        foreach ($case in $expected) {
            if (@(Select-String -LiteralPath $log -Pattern "EXECUTION PASS $case$" -CaseSensitive).Count -ne 1) {
                throw "Missing or duplicate execution result for $case. See $log"
            }
        }
        if ($ExactAttrition) {
            $pattern = 'ATTRITION seed=(\d+) hp=(\d+) turn=(-?\d+) calls=(\d+) branches=(\d+) residual=(\d+) replayResidual=(\d+)$'
            $found = @(Select-String -LiteralPath $log -Pattern $pattern -CaseSensitive)
            if ($found.Count -ne 6) { throw "Expected six exhaustive encounters. See $log" }
            $expectedHp = @(0,3,0,6,8,4)
            $exact = for ($i=0; $i -lt $found.Count; $i++) {
                $g = $found[$i].Matches[0].Groups
                $expectedTurn = if ($expectedHp[$i] -gt 0) { 8 } else { -1 }
                if ([long]$g[1].Value -ne (2514647+9013*$i) -or [int]$g[2].Value -ne $expectedHp[$i] -or
                     [int]$g[3].Value -ne $expectedTurn) { throw "Unexpected attrition start or score. See $log" }
                [pscustomobject]@{solverSha256=$solverHash; seed=$g[1].Value; hp=$g[2].Value; turn=$g[3].Value;
                    calls=$g[4].Value; branches=$g[5].Value; minEnemyHp=$g[6].Value; replayEnemyHp=$g[7].Value}
            }
            $exact | Export-Csv -LiteralPath "$work\attrition-optima.csv" -NoTypeInformation -Encoding UTF8
            $found | ForEach-Object { Write-Output $_.Line }
        }
        $count = $expected.Count
        if (@(Select-String -LiteralPath $log -Pattern "EXECUTION DONE cases=$count$" -CaseSensitive).Count -ne 1 -or
                @(Select-String -LiteralPath $log -Pattern 'EXECUTION PASS ' -CaseSensitive).Count -ne $count) {
            throw "Unexpected execution check count. See $log"
        }
        $pattern='NATIVE EXACT ([a-z]+) nodes=(\d+) wins=(\d+) losses=(\d+) depth=(\d+) best=(\d+)/(\d+)/(\d+) algorithm=([a-z]+)$'
        $optima=@(Select-String -LiteralPath $log -Encoding UTF8 -Pattern $pattern -CaseSensitive | ForEach-Object {
            $g=$_.Matches[0].Groups
            [ordered]@{
                case=$g[1].Value; nodes=[int]$g[2].Value; wins=[int]$g[3].Value; losses=[int]$g[4].Value
                depth=[int]$g[5].Value; hp=[int]$g[6].Value; potions=[int]$g[7].Value; turn=[int]$g[8].Value
                path=$g[9].Value
            }
        })
        $forecasts=@(Select-String -LiteralPath $log -Encoding UTF8 -CaseSensitive -Pattern 'Passive forecasts matched: fights=(\d+) frames=(\d+) ')
        if ($forecasts.Count -ne 1 -or $optima.Count -ne 15) { throw 'Incomplete native comparison results' }
        $matchesFound=$forecasts[0].Matches[0].Groups
        $starts=[int]$matchesFound[1].Value
        $frames=[int]$matchesFound[2].Value
        if ($starts -ne 50*$Repeats -or $frames -ne 14*$starts) { throw 'Unexpected passive forecast count' }
        if ($Report) {
            [ordered]@{solverSha256=$solverHash; passed=$true; cases=$expected; optima=$optima;
                forecastStarts=$starts; forecastFrames=$frames} |
                ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Report -Encoding UTF8
        }
        Select-String -LiteralPath $log -Pattern 'EXECUTION (PASS|DONE) ' -Encoding UTF8 | ForEach-Object { Write-Output $_.Line }
        return
    } elseif ($Mode -eq 'cost-world') {
        $lines=@(Select-String -LiteralPath $log -Pattern 'WORLD-COST ' -CaseSensitive)
        if ($lines.Count -ne (3*$Repeats)) { throw "Incomplete native snapshot costs. See $log" }
        $lines | ForEach-Object { Write-Output $_.Line }
    } elseif ($Mode -like 'cost-*' -and $Mode -ne 'cost-fork') {
        $reports = @(Select-String -LiteralPath $log -Pattern 'COST .*: deck=')
        $expected = switch ($Mode) { 'cost-all' { 5 } 'cost-repeat' { 3 } default { 1 } }
        if ($reports.Count -ne $expected) { throw "Expected $expected cost reports, got $($reports.Count). See $log" }
        foreach ($report in $reports) {
            if ($report.Line -notmatch 'totalNodes=[1-9]\d*\b' -or $report.Line -notmatch 'failures=\[\]') {
                throw "Cost probe had no nodes or one or more expansion failures. See $log"
            }
        }
    } elseif ($Mode -eq 'cost-fork') {
        if (@(Select-String -LiteralPath $log -Pattern 'FORK .*all-old=').Count -ne 3) {
            throw "Missing fork benchmark result. See $log"
        }
    } elseif ($AuditGroups) {
        & python -B "$PSScriptRoot\tools\batch_audit.py" "$work\run.json" $log $Report
        if ($LASTEXITCODE -ne 0) { throw "Incomplete batch audit. See $log" }
        return
    } elseif ($Audit) {
        $rows = @(Select-String -LiteralPath $log -Pattern 'AUDIT case=' -Encoding UTF8 | ForEach-Object {
            $row = [ordered]@{}
            foreach ($match in [regex]::Matches($_.Line,'(\w+)=([^ ]+)')) {
                $row[$match.Groups[1].Value] = $match.Groups[2].Value
            }
            $row['solverSha256'] = $solverHash
            [pscustomobject]$row
        })
        $expected = $scenarios * $Repeats
        if (!$Report) { $Report = Join-Path $work 'audit.csv' }
        $columns = $rows | ForEach-Object { $_.PSObject.Properties.Name } | Select-Object -Unique
        $rows | Select-Object -Property $columns | Export-Csv -LiteralPath $Report -NoTypeInformation -Encoding UTF8
        $rows | Group-Object case,path | Select-Object Name,Count | Format-Table | Out-String | Write-Output
        if ($rows.Count -ne $expected -or !(Select-String -LiteralPath $log -Pattern "AUDIT DONE pairs=$expected failures=0" -Quiet)) {
            throw "Incomplete audit. See $log"
        }
        if ($VaryDecks -and @($rows | Where-Object { $_.deckKey -cnotmatch '^[A-Za-z0-9_-]{43}$' }).Count) {
            throw "Missing deck fingerprint. See $Report"
        }
        if ($RequireWin -and @($rows | Where-Object { $_.win -ne '1' -or [int]$_.hp -le 0 }).Count) {
            throw "Expected a victory on every selected seed. See $Report"
        }
        if ($Strict) {
            $unexpected = @($rows | Where-Object {
                $_.attempts -ne '1' -or $_.rejected -ne '0' -or $_.terminalLine -ne '1' -or
                $_.verified -ne '1' -or $_.clean -ne '1' -or $_.errors -ne '0' -or
                ($_.case -ne 'boss' -and ($_.path -ne 'tactical' -or $_.win -ne '1')) -or
                ($_.case -eq 'boss' -and ($_.path -ne 'phase' -or
                  ($_.win -eq '0' -and ($_.tactics -ne 'defeat' -or $_.paused -ne '1' -or $_.hp -ne '0'))))
            })
            if ($unexpected.Count) {
                $unexpected | Select-Object -First 10 case,seed,path,tactics,attempts,rejected | Format-Table | Out-String | Write-Output
                throw "Expected a verified native replay on each planner case. See $Report"
            }
        }
        if ($CheckResume) {
            $planner = @(Select-String -LiteralPath $log -Pattern 'CHECK resumed=planner ').Count
            $native = @(Select-String -LiteralPath $log -Pattern 'CHECK resumed=beam ').Count
            $refine = @(Select-String -LiteralPath $log -Pattern 'CHECK resumed=refine ').Count
            $defeats = @($rows | Where-Object { $_.path -in @('phase','attrition') -and $_.win -eq '0' }).Count
            $wins = @($rows | Where-Object { $_.path -in @('tactical','phase') -and $_.win -eq '1' }).Count
            Write-Host "Checked resume during planning: $planner, into native search: $native, refining wins: $refine"
            if (!$planner -or $native -ne $defeats -or $refine -ne $wins) { throw "Resume coverage incomplete. Try -SliceMs 1. See $log" }
        }
        if ($Against -or $Mode -eq 'belt') {
            $auditArgs = @()
            if ($Against) { $auditArgs += $Against }
            $auditArgs += $Report
            if ($Only) { $auditArgs += @('--only', $Only) }
            if ($Mode -eq 'belt') { $auditArgs += @('--belt', $work) }
            & python -X utf8 -B "$PSScriptRoot\tools\audit.py" @auditArgs
            if ($LASTEXITCODE -ne 0) { throw "Invalid audit, reference or quality regression. See $Report" }
        }
        Write-Host "Validated $expected solver runs, $Report"
        return
    } elseif (!(Select-String -LiteralPath $log -Pattern 'BENCH case=' -Quiet) -or
              !(Select-String -LiteralPath $log -Pattern 'BENCH DONE' -Quiet)) {
        throw "Incomplete battle benchmark. See $log"
    }
    if ($Mode -in @('battle-bench','guards','complex','field','midfight','catalog','belt')) {
        if (!$Report) { $Report = Join-Path $work 'report.md' }
        & python -B "$PSScriptRoot\tools\report.py" $log --out $Report --scenarios $scenarios --repeats $Repeats --solver-sha256 $solverHash
        if ($LASTEXITCODE -ne 0) { throw "Invalid measurements or quality regression. See $Report and $log" }
        if ($Mode -eq 'belt') {
            $pairedJson=[IO.Path]::ChangeExtension($Report,'.json')
            & python -X utf8 -B "$PSScriptRoot\tools\belt.py" $work --report $pairedJson
            if ($LASTEXITCODE -ne 0) { throw "Invalid optional potion match. See $work" }
        }
    }
} finally {
    if (!$child.HasExited) { $child.Kill(); $child.WaitForExit() }
    $child.Dispose()
}
