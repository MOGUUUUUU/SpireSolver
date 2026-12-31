# Windows PowerShell 5.1 / pwsh. Only read Steam's jars. All game-side work happens
# in a fresh private directory. No game launcher, Workshop discovery or Steam SDK.
# The original cost-* probes have fixed budgets, independent of -BudgetMs/-Repeats.
# Invoke -Mode battle-bench for repeated, comparable solver runs.
# Invoke -Mode execution-check for the native action/selection and potion safety checks.
# Invoke -Mode kernel-check for the isolated step-by-step engine comparisons.
# Numeric guards are single-candidate audits. Their report is a CSV.
# Use -Legacy for the historical hybrid protocols against a frozen hybrid JAR.
# UI fallback for a separate integration test: use a disposable Windows profile
# with a separate game installation and Steam Cloud disabled for that profile,
# then launch ModTheSpire with --mods basemod,sts1-battle-solver --skip-intro.
# Never use an existing player profile as a temporary benchmark directory.
[CmdletBinding()]
param(
    [ValidateSet('cost-normal','cost-all','cost-fork','cost-repeat','cost-slime','cost-world','battle-bench','guards','local-guards','encounter-guards','loss-study','complex','field','midfight','catalog','belt','execution-check','numeric-check','kernel-check')]
    [string]$Mode = 'battle-bench',
    [ValidateRange(300, 600000)][int]$BudgetMs = 1500,
    [ValidateRange(0, 1000000)][int]$Nodes = 0,
    [ValidateRange(0, 1000000000)][int]$SeedOffset = 0,
    [ValidateRange(0, 10000000)][int]$SeedStep = 0,
    [ValidateRange(1, 100)][int]$Repeats = 3,
    [ValidateRange(10, 7200)][int]$TimeoutSeconds = 300,
    [ValidateRange(1,8)][int]$Workers = 4,
    [string]$SteamDir = "${env:ProgramFiles(x86)}\Steam",
    [string]$GameDir = "$SteamDir\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir = "$SteamDir\steamapps\workshop\content\646570",
    [ValidateSet('v030','v020')][string]$Baseline='v030',
    [ValidatePattern('^[a-z0-9-]+$')][string]$Only,
    [switch]$Trace,
    [switch]$ExactAttrition,
    [switch]$Legacy,
    [switch]$Audit,
    [ValidatePattern('^[a-zA-Z0-9,;-]+$')][string]$AuditGroups,
    [string]$Against,
    [switch]$CheckResume,
    [switch]$TimedResume,
    [switch]$NumericPair,
    [switch]$ExpectNumeric,
    [switch]$CoreHoldout,
    [switch]$KernelCases,
    [switch]$KernelTiming,
    [ValidateRange(0,50)][int]$KernelBatches=0,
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
    [string]$Report,
    [string]$LocalReport,
    [switch]$FixedWork,
    [switch]$ResumeGuards,
    [ValidateRange(1,1000000000)][int]$Candidates,
    [switch]$ReplayChecks,
    [switch]$StabilityChecks,
    [switch]$InstalledDiscovery
)
$ErrorActionPreference='Stop'
if (!$SolverJar) { $SolverJar=Join-Path $PSScriptRoot 'dist\SpireSolver.jar' }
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
function Test-FixedVictories([string]$Group, [string]$File) {
    $selection = @()
    if ($Only) { $selection = @('--only', $Only) }
    & python -B "$PSScriptRoot\tools\guard_baselines.py" check $Group $File @selection
    if ($LASTEXITCODE -ne 0) { throw "Fixed victory check failed. See $File" }
}
$fixedBattles = $Mode -in @('local-guards','encounter-guards')
$study = $Mode -eq 'loss-study'
if ($StabilityChecks -and (!$study -or $Only -or $Repeats -lt 2 -or $ReplayChecks -or $Candidates -or
        $SeedOffset -or $VaryDecks -or $Trace -or $InstalledDiscovery)) {
    throw 'Use -Mode loss-study -StabilityChecks -Repeats 2 with the fixed openings and budgets.'
}
if ($ReplayChecks -and (!$study -or $Candidates -or $SeedOffset -or $VaryDecks -or $Trace -or $InstalledDiscovery)) {
    throw 'Use -Mode loss-study -ReplayChecks with the fixed seeds, decks and budgets.'
}
if ($InstalledDiscovery -and (!$study -or !$SeedOffset)) {
    throw '-InstalledDiscovery is only for a separate seeded loss study.'
}
if ($study) {
    if ((!$Candidates -and !$ReplayChecks -and !$StabilityChecks) -or $Nodes -or $Legacy -or $Audit -or $SeedStep -or
            $PSBoundParameters.ContainsKey('BudgetMs') -or $PSBoundParameters.ContainsKey('SliceMs')) {
        throw 'Use -Mode loss-study -Candidates N with no time or native node budget.'
    }
    if ($SeedOffset -and $Trace) { throw 'Seeded studies have no reference moves to trace.' }
    if ($VaryDecks -and !$SeedOffset) { throw 'Use -SeedOffset N with -VaryDecks for a separate study.' }
    if (!$PSBoundParameters.ContainsKey('TimeoutSeconds')) {
        $TimeoutSeconds=if ($SeedOffset) { 7200 } else { 1200 }
    }
} elseif ($Candidates) { throw '-Candidates is for loss-study only' }
if ($LocalReport -and ($Mode -ne 'encounter-guards' -or $Only -or !$Report -or
        $PSBoundParameters.ContainsKey('BudgetMs') -or $PSBoundParameters.ContainsKey('SliceMs'))) {
    throw 'LocalReport requires both complete fixed groups with their own default budgets.'
}
if ($ResumeGuards -and !$LocalReport) { throw 'ResumeGuards requires both groups' }
if ($FixedWork -and $Mode -ne 'encounter-guards') { throw 'FixedWork requires encounter-guards' }
if ($fixedBattles) {
    if ($Legacy -or $Audit -or $Nodes -or $SeedOffset -or $SeedStep -or
        ($Repeats -ne 1 -and $PSBoundParameters.ContainsKey('Repeats'))) {
        throw 'Fixed battles use one numeric solve per opening. Use -Only to select a case.'
    }
    $Repeats=1
    if (!$PSBoundParameters.ContainsKey('BudgetMs')) { $BudgetMs=30000 }
    if (!$PSBoundParameters.ContainsKey('SliceMs')) { $SliceMs=10 }
    if (!$PSBoundParameters.ContainsKey('TimeoutSeconds')) {
        $TimeoutSeconds=if ($Mode -eq 'encounter-guards' -and !$Only) {
            $extra=if ($LocalReport) { 1000 } else { 0 }
            [Math]::Max(1200,[int][Math]::Ceiling(5400.0/$Workers)+$extra)
        } else { 1200 }
    }
}
$numericGuards=$Mode -eq 'guards' -and !$Legacy
if ($numericGuards) {
    if ($Against -or $CheckResume -or $TimedResume -or $NumericPair) {
        throw 'Numeric guards use their own historical baselines and refusal checks'
    }
    $Audit=$true
}
if ($ExpectNumeric -and !$NumericPair) { throw 'ExpectNumeric requires NumericPair' }
if ($NumericPair -and (!$Audit -or (!$TimedResume -and $Mode -ne 'belt') -or
        $CheckResume -or $Strict -or $Against -or $AuditGroups -or $Flight -or $Allocations -or $PauseCandidate)) {
    throw 'NumericPair needs a standalone timed audit (or belt audit) without diagnostic instrumentation'
}
if ($Mode -eq 'numeric-check' -and ($Audit -or $Only -or $Allocations -or $Flight -or $TimedResume -or $Trace -or $PauseCandidate)) {
    throw 'numeric-check instruments a separate JVM and does not produce timing measurements'
}
# Paired protocols and their archived CSV/JSON comparison jobs rank raw HP.
# An unpaired audit with no reference still exercises the installed defaults.
$referenceFire = $Mode -in @('complex','battle-bench') -and
    (!$Audit -or $TimedResume -or $Against -or $AuditGroups)
if ($ExactAttrition -and ($Mode -ne 'execution-check' -or !$Legacy)) { throw 'ExactAttrition compares native death routes and requires execution-check -Legacy' }
$checkKernel = $Mode -in @('execution-check','kernel-check')
if (($KernelTiming -or $KernelBatches) -and !$checkKernel) { throw 'KernelTiming and KernelBatches require execution-check or kernel-check' }
if ($Legacy -and !$checkKernel -and $Mode -ne 'guards') { throw 'Legacy requires guards, execution-check or kernel-check' }
if ($checkKernel -and ($Audit -or $AuditGroups -or $Only)) {
    throw "$Mode runs fixed integration checks, without benchmark or audit options"
}
if ($Mode -eq 'belt' -and ((!$Audit -and ($Only -or $Trace)) -or $CheckResume -or $Baseline -ne 'v030' -or
        $VaryDecks -or $ContinueNoWin -or $RawSpine -or $PhaseMs -or $PhaseWidth -or $PhaseSafety)) {
    throw 'belt runs eight fixed SMART scenarios with v030, or -Audit for verification. Only -Audit supports -Only or -Trace.'
}
$scenarios = if ($Only) { 1 } elseif ($KernelCases) { 15 } elseif ($Mode -eq 'belt') { 8 } elseif ($Mode -in @('guards','complex','catalog')) { 10 } elseif ($Mode -in @('field','midfight')) { 17 } else { 16 }
if (($CheckResume -or $Strict -or $Against -or $RequireWin) -and !$Audit) { throw '-CheckResume, -Strict, -RequireWin and -Against require -Audit' }
if ($VaryDecks -and $Mode -notin @('field','midfight','loss-study')) { throw '-VaryDecks requires field, midfight or loss-study' }
if ($Audit -and $Mode -like 'cost-*') { throw '-Audit requires a battle benchmark' }
if ($Against -and !(Test-Path -LiteralPath $Against -PathType Leaf)) { throw "Missing reference: $Against" }
if ($AuditGroups -and (!$Audit -or $Mode -ne 'battle-bench' -or !$Report -or $Trace -or
        $Only -or $CheckResume -or $Against -or $RequireWin -or $VaryDecks -or $ContinueNoWin)) {
    throw 'AuditGroups is only for a plain audit run with a report directory'
}
if ($Strict -and $Mode -ne 'complex') { throw 'Strict planner coverage applies only to -Mode complex' }
$runDir = if ($checkKernel) { 'build\execution-check\' } else { 'build\bench\' }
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
    legacy = $Legacy.IsPresent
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
    kernelCases = $KernelCases.IsPresent
    kernelBatches = $KernelBatches
    kernelTiming = $KernelTiming.IsPresent
    groups = $AuditGroups
    against = $Against
    checkResume = $CheckResume.IsPresent
    timedResume = $TimedResume.IsPresent
    numericPair = $NumericPair.IsPresent
    expectNumeric = $ExpectNumeric.IsPresent
    strict = $Strict.IsPresent
    requireWin = $RequireWin.IsPresent
    continueNoWin = $ContinueNoWin.IsPresent
    varyDecks = $VaryDecks.IsPresent
    replayChecks = $ReplayChecks.IsPresent
    stabilityChecks = $StabilityChecks.IsPresent
    installedDiscovery = $InstalledDiscovery.IsPresent
    sliceMs = $(if (!$study) { $SliceMs })
    phaseMs = $PhaseMs
    phaseWidth = $PhaseWidth
    phaseSafety = $PhaseSafety
    rawSpine = $RawSpine.IsPresent
    exactAttrition = $ExactAttrition.IsPresent
    budgetMs = $(if (!$study) { $BudgetMs })
    candidates = $Candidates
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
    if (!$TimedResume -or $Mode -ne 'catalog' -or $KernelCases) { throw 'CoreHoldout requires its own timed catalog audit' }
    # Replace only the fixture provider in the isolated harness classpath.
    $entry += Join-Path $PSScriptRoot 'tools\holdout\CatalogBattles.java'
}
if ($KernelCases) {
    if (!$TimedResume -or $Mode -ne 'catalog') { throw 'KernelCases requires a timed catalog audit' }
    $entry += Join-Path $PSScriptRoot 'tools\kernel\CatalogBattles.java'
}
if ($TimedResume) {
    if (!$Audit -or $CheckResume -or $ContinueNoWin -or $AuditGroups -or $Mode -notin @('field','midfight','complex','catalog')) {
        throw 'TimedResume requires a standalone field/midfight/complex/catalog audit'
    }
}
if ($TimedResume -or ($Mode -eq 'belt' -and $Audit) -or $Mode -in @('numeric-check','guards') -or $fixedBattles -or $study) {
    # Use exactly the same probe class ahead of both JARs. Solver classes
    # still come from the selected binary. Report the actual starting HP
    # for both sides, including turn-two and optional-potion fixtures.
    $entry += Join-Path $PSScriptRoot 'src\main\java\sts1solver\probe\BattleBench.java'
}
if ($Mode -eq 'numeric-check') {
    $entry += Join-Path $PSScriptRoot 'tools\bench\NumericCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\NumericProbe.java'
}
if ($Mode -eq 'belt' -or $referenceFire) {
    $entry += Join-Path $PSScriptRoot 'tools\bench\BeltBenchmark.java'
}
if ($study) {
    $studyFile=if ($StabilityChecks) { 'guard-stability.tsv' } elseif ($ReplayChecks) { 'loss-replays.tsv' } else { 'loss-study.tsv' }
    Copy-Item -LiteralPath "$PSScriptRoot\tests\$studyFile" -Destination $work
    if ($ReplayChecks) { Copy-Item -LiteralPath "$PSScriptRoot\tests\replay-openings.tsv" -Destination $work }
    $entry += Join-Path $PSScriptRoot 'tools\bench\vanilla\LossStudy.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\vanilla\PrefixTrace.java'
}
if ($Mode -eq 'encounter-guards' -or $study) {
    Copy-Item -LiteralPath "$PSScriptRoot\tests\encounter-guards.tsv" -Destination $work
    $entry += Join-Path $PSScriptRoot 'tools\bench\vanilla\EncounterGuards.java'
}
if ($fixedBattles -or $study) {
    $entry += Join-Path $PSScriptRoot 'tools\bench\vanilla\LocalGuards.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\vanilla\VanillaCheck.java'
}
if ($checkKernel -or $fixedBattles -or $study) {
    $entry += Join-Path $PSScriptRoot 'tools\bench\ExecutionCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\KernelCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\KernelTiming.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\SlimeScheduleCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\PhaseKernelCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\MirrorCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\ForecastCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\InventoryCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\LiveProfileCheck.java'
    $entry += Join-Path $PSScriptRoot 'tools\bench\ModFixtures.java'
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
    "-Duser.home=$private","-Djava.io.tmpdir=$temp",
    "-Dsts1bench.resume=$($CheckResume.IsPresent)","-Dsts1bench.sliceMs=$SliceMs",
    "-Dsts1solver.continueNoWin=$($ContinueNoWin.IsPresent)","-Dsts1bench.varyDecks=$($VaryDecks.IsPresent)",
    "-Dsts1bench.rawSpine=$($RawSpine.IsPresent)","-Dsts1bench.audit=$($Audit.IsPresent)","-Dsts1bench.baseline=$Baseline","-Dsts1bench.only=$Only","-Dsts1bench.trace=$($Trace.IsPresent)",
    "-Dsts1bench.repeats=$Repeats","-Dsts1bench.nodes=$Nodes","-Dsts1bench.seedOffset=$SeedOffset","-Dsts1bench.seedStep=$SeedStep",'-cp',$classpath,'BenchBoot',$Mode)
# Local reconstructions use their own fixed budgets unless explicitly overridden.
if (!$LocalReport -and ($Mode -ne 'local-guards' -or $PSBoundParameters.ContainsKey('BudgetMs'))) {
    $argv = @("-Dsts1bench.budgetMs=$BudgetMs") + $argv
}
if ($study) { $argv = @("-Dsts1bench.candidates=$Candidates") + $argv }
if ($ReplayChecks) { $argv = @('-Dsts1bench.replayChecks=true') + $argv }
if ($StabilityChecks) { $argv = @('-Dsts1bench.stability=true') + $argv }
if ($InstalledDiscovery) { $argv = @('-Dsts1bench.discovery=true') + $argv }
if ($PauseCandidate) {
    if (!$Audit -or !$TimedResume) { throw 'Scheduling fault test requires a timed audit' }
    $argv = @("-Dsts1bench.pauseAt=$PauseCandidate","-Dsts1bench.pauseMs=$PauseMillis") + $argv
}
if ($EdgeAudit) { $argv = @('-Dsts1solver.edgeAudit=true') + $argv }
if ($Flight) { $argv = @("-XX:FlightRecorderOptions=repository=$env:TEMP","-XX:StartFlightRecording=settings=$PSScriptRoot\tools\bench\solver.jfc,dumponexit=true,filename=$work\solver.jfr") + $argv }
if ($ExactAttrition) { $argv = @('-Dsts1bench.exactAttrition=true') + $argv }
if ($Legacy) { $argv = @('-Dsts1bench.legacy=true') + $argv }
if ($numericGuards) { $argv = @('-Dsts1bench.numericGuards=true') + $argv }
if ($KernelTiming) { $argv = @('-Dsts1bench.kernelTiming=true') + $argv }
if ($KernelBatches) { $argv = @("-Dsts1bench.kernelBatches=$KernelBatches") + $argv }
if ($referenceFire) { $argv = @('-Dsts1bench.referenceFire=true') + $argv }
if ($Allocations) { $argv = @('-Dsts1bench.allocations=true') + $argv }
if ($TimedResume) { $argv = @('-Dsts1bench.timedResume=true') + $argv }
if ($NumericPair) { $argv = @('-Dsts1bench.numericPair=true', "-Dsts1bench.expectNumeric=$($ExpectNumeric.IsPresent)") + $argv }
if ($AuditGroups) { $argv = @("-Dsts1bench.groups=$AuditGroups") + $argv }
if ($PhaseSafety) { $argv = @("-Dsts1bench.phaseSafety=$PhaseSafety") + $argv }
if ($PhaseWidth) { $argv = @("-Dsts1bench.phaseWidth=$PhaseWidth") + $argv }
if ($PhaseMs) { $argv = @("-Dsts1bench.phaseMs=$PhaseMs", "-Dsts1bench.phaseLimit=50000000") + $argv }
function Write-FixedResults([string]$Mode, [string]$Report) {
    $rows = @(Import-Csv -LiteralPath "$work\$Mode.csv")
    if (!$Report) { $Report = Join-Path $work ($Mode.Replace('-guards','-results.csv')) }
    $rows | Select-Object *,@{Name='solverSha256';Expression={$solverHash}} |
        Export-Csv -LiteralPath $Report -NoTypeInformation -Encoding UTF8
    Test-FixedVictories $Mode $Report
    $rows = @(Import-Csv -LiteralPath $Report)
    $rows | Format-Table case,victoryHp,potions,passive,turn,gold,maxHpGain,upgrades,dagger,genetic,bottleDelta,guardQuality | Out-String | Write-Output
    $improved = @($rows | Where-Object { $_.guardQuality -ceq 'improved' }).Count
    $tied = @($rows | Where-Object { $_.guardQuality -ceq 'tied' }).Count
    if (!$rows.Count -or ($improved + $tied) -ne $rows.Count) { throw "Invalid $Mode results. See $Report" }
    Write-Host "$Mode victories verified=$($rows.Count) improved=$improved tied=$tied, $Report"
}
$splitLocal = $LocalReport -or ($Mode -eq 'local-guards' -and !$Only -and $Workers -gt 1)
if ($Mode -eq 'encounter-guards' -or $splitLocal) {
    @{java=$java; args=$argv; workers=$Workers; timeout=$TimeoutSeconds; only=$Only; local=$splitLocal; fixedWork=$FixedWork.IsPresent; resumeGuards=$ResumeGuards.IsPresent} |
        ConvertTo-Json -Depth 3 | Set-Content -Encoding UTF8 -LiteralPath "$work\workers.json"
    & python -B "$PSScriptRoot\tools\encounter_workers.py" $work
    if ($LASTEXITCODE -ne 0) { throw "Fixed regression failed, see $work" }
    if ((Get-FileHash -LiteralPath "$work\solver.jar").Hash -ne $solverHash) { throw 'Fixed solver changed' }
    if ($splitLocal -and (Test-Path "$work\local-rest\home\sts1-battle-solver\solver.log")) {
        Select-String -LiteralPath "$work\local-rest\home\sts1-battle-solver\solver.log" -Pattern 'LOCAL witness' |
            ForEach-Object { Write-Output $_.Line }
    }
    if ($LocalReport) {
        Write-FixedResults 'local-guards' $LocalReport | Tee-Object -FilePath ([IO.Path]::ChangeExtension($LocalReport,'txt'))
    }
    Write-FixedResults $Mode $Report
    return
}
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
    if ($study) {
        $rows = @(Import-Csv -LiteralPath "$work\loss-study.csv" -Encoding UTF8)
        $expected = if ($Only) { 1 } elseif ($ReplayChecks -or $StabilityChecks) {
            @(Import-Csv -LiteralPath "$work\$studyFile" -Delimiter "`t").Count
        } elseif ($SeedOffset) { 140 } else { 30 }
        $discovery = if ($InstalledDiscovery) { 'installed' } else { 'raw' }
        if ($rows.Count -ne $expected -or @($rows | Where-Object {
                $_.discovery -ne $discovery -or (!$ReplayChecks -and !$StabilityChecks -and [int]$_.limit -ne $Candidates) -or
                    ($StabilityChecks -and $_.status -ne 'verified') -or
                    [int]$_.repeats -ne $Repeats
            }).Count -or (Get-FileHash -LiteralPath "$work\solver.jar").Hash -ne $solverHash) {
            throw "Incomplete loss study or changed solver. See $work"
        }
        if (!$Report) { $Report = Join-Path $work 'loss-results.csv' }
        if ($Trace) {
            Copy-Item -LiteralPath "$work\prefixes.csv" -Destination ([IO.Path]::ChangeExtension($Report,'prefixes.csv'))
            Copy-Item -LiteralPath "$work\phases.csv" -Destination ([IO.Path]::ChangeExtension($Report,'phases.csv'))
        }
        $rows | Select-Object *,@{Name='solverSha256';Expression={$solverHash}} |
            Export-Csv -LiteralPath $Report -NoTypeInformation -Encoding UTF8
        $rows | Format-Table case,workNodes,status,victoryHp,price,cost,referenceHp,prefix,reason | Out-String | Write-Output
        $limits=if ($ReplayChecks -or $StabilityChecks) { 'per fixture' } else { $Candidates }
        Write-Host "Loss study cases=$expected repetitions=$Repeats candidates=$limits, $Report"
        return
    }
    if ($fixedBattles) {
        Select-String -LiteralPath $log -Pattern 'LOCAL witness' | ForEach-Object { Write-Output $_.Line }
        Write-FixedResults $Mode $Report
        return
    }
    # The upstream CostProbe always prints "passed=1", even when FTUE, a
    # missing class or an uninitialized game service prevented all search.
    if ($Mode -eq 'numeric-check') {
        $cases=@('calibration','quick','resume','refine','phase','solve','portfolio','mismatch','unsupported','third-party',
                 'vanilla-resume','vanilla-refine','vanilla-mismatch')
        $lines=@(Select-String -LiteralPath $log -Pattern ' INFO NUMERIC PASS ' -CaseSensitive)
        if ($lines.Count -ne $cases.Count) { throw "Unexpected numeric check count. See $log" }
        foreach ($case in $cases) {
            if (@($lines | Where-Object { $_.Line -cmatch " INFO NUMERIC PASS $case " }).Count -ne 1) {
                throw "Missing or duplicate numeric result for $case. See $log"
            }
        }
        $lines | ForEach-Object { Write-Output $_.Line }
        if ($Report) {
            [ordered]@{solverSha256=$solverHash; passed=$true; observations=@($lines | ForEach-Object {
                $_.Line -replace '^.*? INFO NUMERIC PASS ',''
            })} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $Report -Encoding UTF8
        }
        return
    }
    if ($Mode -eq 'execution-check') {
        $expected = @('discard-auto','discard-stop-queued','discard-stop-open','guarded-discard',
            'potion-replaced','potion-disabled','potion-duplicate','guarded-battle',
            'world-partial-install','world-interrupted-uninstall','shared-budget','phase-retry','passive-draw','native-optima','passive-inventory','discard-order','native-regressions',
            'live-profile','optional-belt','world-fingerprint')
        if (!$Legacy) { $expected=@($expected | Where-Object { $_ -ne 'passive-draw' }) -replace '^phase-retry$','phase-mismatch' }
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
        if ($optima.Count -ne 15 -or @($optima | ForEach-Object { $_.case } | Sort-Object -Unique).Count -ne 15) {
            throw 'Incomplete native comparison results'
        }
        $execution=[ordered]@{solverSha256=$solverHash; passed=$true; cases=$expected; optima=$optima}
        if ($Legacy) {
            if ($forecasts.Count -ne 1) { throw 'Incomplete native forecast results' }
            $matchesFound=$forecasts[0].Matches[0].Groups
            $starts=[int]$matchesFound[1].Value
            $frames=[int]$matchesFound[2].Value
            if ($starts -ne 50*$Repeats -or $frames -ne 14*$starts) { throw 'Unexpected passive forecast count' }
            $execution['forecastStarts']=$starts
            $execution['forecastFrames']=$frames
        } else {
            $uncovered=@(Select-String -LiteralPath $log -Encoding UTF8 -CaseSensitive -Pattern 'BELT NO ROUTE status=(incomplete|unsupported) case=(.*)$' | ForEach-Object {
                [ordered]@{status=$_.Matches[0].Groups[1].Value;case=$_.Matches[0].Groups[2].Value}
            })
            $verified=@(Select-String -LiteralPath $log -CaseSensitive -Pattern 'BELT VERIFIED case=').Count
            $beltOptima=@(Select-String -LiteralPath $log -CaseSensitive -Pattern 'BELT (INJURED|OPTIMUM) ').Count
            if ($forecasts.Count -or $verified -ne 72 -or $uncovered.Count -ne 0 -or $beltOptima -ne 6) {
                throw "Unexpected numeric execution coverage (belt=$verified uncovered=$($uncovered.Count) optima=$beltOptima). See $log"
            }
            $execution['protocol']='numeric'
            $folder = if ($Report) { Split-Path -Parent ([IO.Path]::GetFullPath($Report)) } else { $work }
            $nativeReport = Join-Path $folder 'native.csv'
            Select-String -LiteralPath $log -Pattern ' INFO Native regression case=' -CaseSensitive | ForEach-Object {
                $row = [ordered]@{solverSha256=$solverHash}
                foreach ($match in [regex]::Matches($_.Line,'(\w+)=([^ ]+)')) {
                    $row[$match.Groups[1].Value] = $match.Groups[2].Value
                }
                [pscustomobject]$row
            } | Export-Csv -LiteralPath $nativeReport -NoTypeInformation -Encoding UTF8
            Test-FixedVictories native $nativeReport
            $execution['beltVerified']=$verified
            $execution['beltOptima']=$beltOptima
            $execution['beltUncovered']=$uncovered
            Write-Output "Belt verified=$verified nativeOptima=$beltOptima uncovered=$($uncovered.Count)"
            foreach ($row in $uncovered) { Write-Output "  $($row.status) $($row.case)" }
        }
    }
    if ($checkKernel) {
        $guard=if ($Legacy) { 'fallback' } else { 'mismatch' }
        $pattern='KERNEL roots=(\d+) branches=(\d+) actions=(\d+) turns=(\d+) shuffles=(\d+) randomTargets=(\d+) verifiedWins=(\d+) '+$guard+'=checked$'
        $checks=@(Select-String -LiteralPath $log -Pattern $pattern -Encoding UTF8 -CaseSensitive)
        if ($checks.Count -ne 1) { throw "Missing kernel comparison. See $log" }
        $g=$checks[0].Matches[0].Groups
        $kernel=[ordered]@{roots=[int]$g[1].Value; branches=[int]$g[2].Value; actions=[int]$g[3].Value
            turns=[int]$g[4].Value; shuffles=[int]$g[5].Value; randomTargets=[int]$g[6].Value; verifiedWins=[int]$g[7].Value}
        if ($kernel.roots -lt (136+32*$KernelBatches) -or $kernel.branches -lt (288+96*$KernelBatches) -or
            $kernel.actions -lt 4111 -or $kernel.turns -lt 1263 -or
            $kernel.shuffles -lt 783 -or $kernel.randomTargets -lt 875 -or
            $kernel.verifiedWins -lt 15) { throw "Incomplete kernel comparison. See $log" }
        Write-Output $checks[0].Line
        if ($KernelBatches) {
            $extra=@(Select-String -LiteralPath $log -Pattern 'KERNEL EXTRA batches=(\d+) actions=(\d+) wins=(\d+) losses=(\d+)$' -CaseSensitive)
            if ($extra.Count -ne 1) { throw "Missing extra walks. See $log" }
            $g=$extra[0].Matches[0].Groups
            $kernel['extra']=[ordered]@{batches=[int]$g[1].Value; actions=[int]$g[2].Value
                wins=[int]$g[3].Value; losses=[int]$g[4].Value}
            if ($kernel.extra.batches -ne $KernelBatches -or $kernel.extra.wins -lt 1 -or
                    $kernel.extra.losses -lt 1 -or ($kernel.extra.wins+$kernel.extra.losses) -gt (96*$KernelBatches) -or
                    $kernel.actions -lt (4111+$kernel.extra.actions)) {
                throw "Incomplete extra walks. See $log"
            }
            Write-Output $extra[0].Line
        }
        if ($KernelTiming) {
            $pattern='KERNEL TIMING branches=(\d+) actions=(\d+) runs=(\d+) stepsPerRun=(\d+) nsPerStep=([\d.]+) stepsPerSecond=(\d+) bytesPerRun=(\d+)$'
            $timing=@(Select-String -LiteralPath $log -Pattern $pattern -CaseSensitive)
            if ($timing.Count -ne 1) { throw "Missing kernel measurements. See $log" }
            $g=$timing[0].Matches[0].Groups
            if ([int]$g[1].Value -ne $kernel.branches -or [int]$g[2].Value -ne $kernel.actions -or
                    [int]$g[3].Value -ne 7 -or [long]$g[4].Value -ne (3000*$kernel.actions)) {
                throw "Timed paths differ from verified paths. See $log"
            }
            $kernel['timing']=[ordered]@{branches=[int]$g[1].Value; actions=[int]$g[2].Value
                runs=[int]$g[3].Value; stepsPerRun=[long]$g[4].Value; nsPerStep=[double]$g[5].Value
                stepsPerSecond=[long]$g[6].Value; bytesPerRun=[long]$g[7].Value}
            Write-Output $timing[0].Line
        }
        $slime=@(Select-String -LiteralPath $log -Pattern 'SLIME KERNEL roots=(\d+) turns=(\d+) waves=(\d+) ms=' -CaseSensitive)
        if ($slime.Count -ne 1) { throw "Missing split comparison. See $log" }
        $g=$slime[0].Matches[0].Groups
        $kernel['splitRoots']=[int]$g[1].Value
        $kernel['splitTurns']=[int]$g[2].Value
        $kernel['splitWaves']=[int]$g[3].Value
        if ($kernel.splitRoots -lt 35 -or $kernel.splitTurns -lt 427 -or $kernel.splitWaves -lt 16065) {
            throw "Incomplete split comparison. See $log"
        }
        Write-Output $slime[0].Line
        $phase=@(Select-String -LiteralPath $log -Pattern 'PHASE KERNEL setupSteps=(\d+) branchSteps=(\d+) fourTargets=checked$' -CaseSensitive)
        if ($phase.Count -ne 1) { throw "Missing phase replay. See $log" }
        $g=$phase[0].Matches[0].Groups
        $kernel['setupSteps']=[int]$g[1].Value
        $kernel['branchSteps']=[int]$g[2].Value
        if ($kernel.setupSteps -lt 49 -or $kernel.branchSteps -lt 36) { throw "Incomplete phase replay. See $log" }
        Write-Output $phase[0].Line
        $resumed=@(Select-String -LiteralPath $log -Pattern 'RESUMED PHASE roots=(\d+) actions=(\d+)$' -CaseSensitive)
        if ($resumed.Count -ne 1) { throw "Missing phase recapture. See $log" }
        $g=$resumed[0].Matches[0].Groups
        $kernel['resumedRoots']=[int]$g[1].Value
        $kernel['resumedActions']=[int]$g[2].Value
        if ($kernel.resumedRoots -lt 18 -or $kernel.resumedActions -lt 96) { throw "Incomplete phase recapture. See $log" }
        Write-Output $resumed[0].Line
        $kernel['solverSha256']=$solverHash
        $kernel['guard']=$guard
        $kernel | ConvertTo-Json | Set-Content -LiteralPath "$work\kernel.json" -Encoding UTF8
        if ($Mode -eq 'kernel-check') {
            if ($Report) { Copy-Item -LiteralPath "$work\kernel.json" -Destination $Report -Force }
            return
        }
        if ($Report) {
            if (!$Legacy) { $execution['kernel']=$kernel }
            $execution | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Report -Encoding UTF8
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
        if ($ExpectNumeric -and $Mode -eq 'belt') {
            & python -X utf8 -B "$PSScriptRoot\tools\deep_compare.py" --numeric-belt $work $Report
            if ($LASTEXITCODE -ne 0) { throw "Numeric belt audit failed. See $Report" }
        } elseif ($Against -or $Mode -eq 'belt') {
            $auditArgs = @()
            if ($Against) { $auditArgs += $Against }
            $auditArgs += $Report
            if ($Only) { $auditArgs += @('--only', $Only) }
            if ($Mode -eq 'belt') { $auditArgs += @('--belt', $work) }
            & python -X utf8 -B "$PSScriptRoot\tools\audit.py" @auditArgs
            if ($LASTEXITCODE -ne 0) { throw "Invalid audit, reference or quality regression. See $Report" }
        }
        if ($numericGuards) {
            if ($Repeats -eq 1 -and !$SeedOffset) {
                Test-FixedVictories guards $Report
                $rows = @(Import-Csv -LiteralPath $Report)
            }
            $wins=@($rows | Where-Object { $_.status -ceq 'verified' -and $_.win -ceq '1' -and $_.verified -ceq '1' }).Count
            $refused=@($rows | Where-Object { $_.status -ceq 'unsupported' -and $_.win -ceq '0' -and $_.verified -ceq '0' -and $_.guardQuality -ceq 'unsupported' }).Count
            $improved=@($rows | Where-Object { $_.guardQuality -ceq 'improved' }).Count
            $tied=@($rows | Where-Object { $_.guardQuality -ceq 'tied' }).Count
            if ($wins+$refused -ne $expected -or $improved+$tied -ne $wins) { throw "Unaccounted numeric guard result. See $Report" }
            Write-Host "Numeric guards verified wins=$wins improved=$improved tied=$tied unsupported=$refused, $Report"
        } elseif ($NumericPair) { Write-Host "Recorded $expected runs for paired validation, $Report" }
        else { Write-Host "Validated $expected solver runs, $Report" }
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
