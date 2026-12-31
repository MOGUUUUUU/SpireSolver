# Build once per invocation. Every stage of a release receives an identical private JAR.
# Coverage runs only the candidate against saved, paired results. Full measures both.
# Quick checks the numeric solver without requiring a historical build.
# Supply -BaselineJar for a paired smoke test. Use -Suite legacy -SolverJar
# with a frozen hybrid binary to reproduce the historical quick checks.
[CmdletBinding()]
param(
    [ValidateSet('unit','stress','quick','numeric-release','legacy','belt','complex','coverage','extended','challenge','holdout','validation','crosscheck','shuffle','varied','catalog','defaults','full','release')][string]$Suite='quick',
    [string]$SolverJar,
    [string]$BaselineJar,
    [switch]$FixedWork,
    [switch]$ResumeGuards,
    [ValidateRange(1,8)][int]$Workers=([Math]::Min(7,[Math]::Max(1,[int][Math]::Floor([Environment]::ProcessorCount/2.0)))),
    [ValidateRange(1,900000000)][int]$ChallengeSeed=34385807,
    [switch]$SeparateProcesses,
    [string]$ReferenceDir,
    [string]$SteamDir = "${env:ProgramFiles(x86)}\Steam",
    [string]$GameDir = "$SteamDir\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir = "$SteamDir\steamapps\workshop\content\646570"
)
$ErrorActionPreference='Stop'
if ($FixedWork -and $Suite -ne 'quick') { throw 'FixedWork requires quick. Release requires timed results.' }
if ($ResumeGuards -and $Suite -notin @('quick','numeric-release')) { throw 'ResumeGuards requires quick or numeric-release' }
if ($SolverJar -and $Suite -notin @('quick','numeric-release','legacy')) { throw 'SolverJar is only valid for quick, numeric-release and legacy checks. Release and full require a fresh build.' }
if ($Suite -eq 'legacy' -and !$SolverJar) { throw '-Suite legacy requires -SolverJar pointing to a hybrid binary' }
if ($SolverJar) { $SolverJar=(Resolve-Path -LiteralPath $SolverJar).ProviderPath }
if ($BaselineJar) {
    if ($Suite -ne 'quick') { throw 'BaselineJar is only valid for quick numeric checks' }
    $BaselineJar=(Resolve-Path -LiteralPath $BaselineJar).ProviderPath
}
# Windows PowerShell 5.1 can evaluate default parameters before assigning
# PSScriptRoot, resolving the reference fixtures to the root of the drive.
if (!$ReferenceDir) { $ReferenceDir=Join-Path $PSScriptRoot 'dist' }
$locationArgs=@{GameDir=$GameDir; WorkshopDir=$WorkshopDir}

function Get-ExtendedRegressionPlan([string]$Directory) {
    $jsonPlan = & python -B "$PSScriptRoot\tools\qualification.py" $Directory --suite extended --plan
    if ($LASTEXITCODE -ne 0) { throw 'Incomplete or inconsistent extended reference reports.' }
    $plan = $jsonPlan | ConvertFrom-Json
    Write-Host "Extended regression: $($plan.pairs) paired reference cases"
    return $plan
}

function Update-FixedVictories([string]$Run) {
    & python -B "$PSScriptRoot\tools\guard_baselines.py" promote $Run
    if ($LASTEXITCODE -ne 0) { throw 'Fixed victory baseline update failed.' }
}

function Invoke-CombatVerification {
    param([string]$Suite, [string]$Run, [string]$Jar, [int]$ChallengeSeed, [bool]$CustomSeed,
          [string]$ReferenceDir, [object]$ExtendedPlan)
    if ($Suite -eq 'extended') { $ChallengeSeed = [int]$extendedPlan.challengeOffset }
    New-Item -ItemType Directory -Path $run | Out-Null
    Copy-Item -LiteralPath $Jar -Destination "$run\solver.jar"
    $sha256=(Get-FileHash -LiteralPath "$run\solver.jar" -Algorithm SHA256).Hash
    Set-Content -LiteralPath "$run\solver.sha256" -Encoding ASCII -Value "$sha256  solver.jar"
    if ($Suite -eq 'quick') {
        Write-Host "Numeric verification: $run | $sha256"
        $elapsed=[Diagnostics.Stopwatch]::StartNew()
        Write-Host "Quick verification uses up to $Workers concurrent processes"
        # One isolated PowerShell process runs the checks and fixed-work studies
        # while the other slots are shared by the two timed battle groups.
        $checks = {
            param($root,$run,$sha256,$game,$workshop)
            $ErrorActionPreference='Stop'
            Set-Location -LiteralPath $root
            $locationArgs=@{GameDir=$game; WorkshopDir=$workshop}
            # execution-check includes the full kernel, split and recapture comparisons.
            foreach ($mode in 'execution-check','numeric-check') {
                & "$root\bench.ps1" @locationArgs -Mode $mode -TimeoutSeconds 180 -SolverJar "$run\solver.jar" -Report "$run\$mode.json" |
                    Tee-Object -FilePath "$run\$mode.txt" | Write-Output
                if ((Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw "Solver binary changed during $mode" }
            }
            # New content must use the same frozen binary as the numeric guards.
            & python -B "$root\tools\bench\hybrid\run.py" "$run\hybrid" --jar "$run\solver.jar" --game $game --workshop $workshop |
                Tee-Object -FilePath "$run\hybrid.txt" | Write-Output
            if ($LASTEXITCODE -ne 0 -or (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) {
                throw 'Dual-engine isolation or replay check failed.'
            }
            # A winning route can legitimately save its bottles. Exercise each
            # actual potion effect independently with and without Sacred Bark.
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry ItemCheck -Cases 'Potion.' -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\potions.txt" | Write-Output
            if (!(Select-String -LiteralPath "$run\potions.txt" -Pattern 'ITEM GROUP potion passed=84 failed=0 steps=84' -Quiet) -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete potion checks or changed solver.' }
            # Timed fights use unpatched DiscoveryAction. Verify its discarded
            # draws separately as well as the installed mod's single-offer path.
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry ItemCheck -Cases 'Potion.' -RawDiscovery -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\potions-raw.txt" | Write-Output
            if (!(Select-String -LiteralPath "$run\potions-raw.txt" -Pattern 'ITEM GROUP potion passed=84 failed=0 steps=84' -Quiet) -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete raw potion checks or changed solver.' }
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry CardInteractions -Cases 'master-offers,generate-hand' -RawDiscovery -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\discovery-raw.txt" | Write-Output
            if (!(Select-String -LiteralPath "$run\discovery-raw.txt" -Pattern 'CARD INTERACTIONS roots=2 .* errors=0$' -Quiet) -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete raw Discovery checks or changed solver.' }
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry ItemCheck -Cases 'Enemy.parasite.' -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\growth-relics.txt" | Write-Output
            if (!(Select-String -LiteralPath "$run\growth-relics.txt" -Pattern 'ITEM GROUP relic passed=2 failed=0 steps=4' -Quiet) -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete growth relic checks or changed solver.' }
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry ItemCheck -Cases 'Victory.' -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\victory-relics.txt" | Write-Output
            if (!(Select-String -LiteralPath "$run\victory-relics.txt" -Pattern 'ITEM GROUP victory passed=16 failed=0 steps=16' -Quiet) -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete victory checks or changed solver.' }
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry ItemCheck -Cases 'Belt.' -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\belt.txt" | Write-Output
            $belt=Select-String -LiteralPath "$run\belt.txt" -Pattern 'ITEM GROUP belt passed=(\d+) failed=0'
            if (!$belt -or [int]$belt.Matches[0].Groups[1].Value -lt 196 -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete belt checks or changed solver.' }
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry ItemCheck -Cases 'Belt.chaosTime.' -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\belt-chaostime.txt" | Write-Output
            if (!(Select-String -LiteralPath "$run\belt-chaostime.txt" -Pattern 'ITEM GROUP belt passed=2 failed=0 steps=2' -Quiet) -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete chaosTime belt checks or changed solver.' }
            # Compare both continuous and freshly imported decisions. The
            # existing card harness uses the installed Discovery hook. The
            # queue checks and the timed victory suites use the raw engine.
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry CardInteractions -Cases all -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\card-interactions.txt" | Write-Output
            $cards=Select-String -LiteralPath "$run\card-interactions.txt" -Pattern 'CARD INTERACTIONS roots=(\d+) .* errors=0$'
            if (!$cards -or [int]$cards.Matches[0].Groups[1].Value -lt 313 -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete card interactions or changed solver.' }
            & "$root\tools\bench\vanilla\check.ps1" @locationArgs -Entry EnemyBossCheck -Cases 'Parity,Queue,Constricted' -RawDiscovery -Compiled -Jar "$run\solver.jar" |
                Tee-Object -FilePath "$run\end-turn-queue.txt" | Write-Output
            $queue=Select-String -LiteralPath "$run\end-turn-queue.txt" -Pattern 'ENEMY BOSS cases=(\d+) .* failed=0$'
            $parityGroup=Select-String -LiteralPath "$run\end-turn-queue.txt" -Pattern 'ENEMY BOSS GROUP Parity passed=(\d+) failed=0$'
            $queueGroup=Select-String -LiteralPath "$run\end-turn-queue.txt" -Pattern 'ENEMY BOSS GROUP Queue passed=(\d+) failed=0$'
            $constrictedGroup=Select-String -LiteralPath "$run\end-turn-queue.txt" -Pattern 'ENEMY BOSS GROUP Constricted passed=(\d+) failed=0$'
            if (!$queue -or [int]$queue.Matches[0].Groups[1].Value -lt 95 -or
                !$parityGroup -or [int]$parityGroup.Matches[0].Groups[1].Value -lt 38 -or
                !$queueGroup -or [int]$queueGroup.Matches[0].Groups[1].Value -lt 49 -or
                !$constrictedGroup -or [int]$constrictedGroup.Matches[0].Groups[1].Value -lt 8 -or
                (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Incomplete parity/queue/constricted checks or changed solver.' }
            & "$root\bench.ps1" @locationArgs -Mode guards -Nodes 5200 -BudgetMs 20000 -Repeats 1 -SolverJar "$run\solver.jar" -Report "$run\guards.csv" |
                Tee-Object -FilePath "$run\guards.txt" | Write-Output
            if ((Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw "Solver binary changed during guards" }
            # This development corpus is separate from the timed release scores.
            # A second, observed solve must reproduce each independent solve exactly.
            & "$root\bench.ps1" @locationArgs -Mode loss-study -Candidates 6500000 -Repeats 1 -Trace -SolverJar "$run\solver.jar" -Report "$run\loss-study.csv" |
                Tee-Object -FilePath "$run\loss-study.txt" | Write-Output
            $study = @(Import-Csv -LiteralPath "$run\loss-study.csv")
            if ($study.Count -ne 30 -or @($study | Where-Object {
                $_.status -ne 'verified' -or $_.discovery -ne 'raw' -or $_.solverSha256 -ne $sha256 -or !$_.reason -or $_.reason -eq 'NO_BEAM'
            }).Count -or (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) {
                throw 'Incomplete loss study or changed solver'
            }
            # Reproduce known replay failures from their unopened encounter,
            # including the original deck, random streams and candidate cap.
            & "$root\bench.ps1" @locationArgs -Mode loss-study -ReplayChecks -Repeats 1 -SolverJar "$run\solver.jar" -Report "$run\loss-replays.csv" |
                Tee-Object -FilePath "$run\loss-replays.txt" | Write-Output
            $replays = @(Import-Csv -LiteralPath "$run\loss-replays.csv")
            if ($replays.Count -ne 33 -or @($replays | Where-Object {
                $_.status -ne 'verified' -or $_.discovery -ne 'raw' -or $_.solverSha256 -ne $sha256
            }).Count -or (Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) {
                throw 'Incomplete replay checks or changed solver'
            }
            foreach ($opening in (Import-Csv -LiteralPath "$root\tests\replay-openings.tsv" -Delimiter "`t")) {
                $result = @($replays | Where-Object { $_.case -eq $opening.case })
                if ($result.Count -ne 1 -or [int]$result[0].victoryHp -lt [int]$opening.victoryHp -or
                    ([int]$result[0].victoryHp -eq [int]$opening.victoryHp -and [int]$result[0].resources -gt [int]$opening.resources)) {
                    throw "Replay regression: $($opening.case)"
                }
            }
            # Diagnostic only. Both DFS runs start from scratch. Their scores
            # never substitute for the timed guard or enter a release baseline.
            & "$root\bench.ps1" @locationArgs -Mode loss-study -StabilityChecks -Repeats 2 -SolverJar "$run\solver.jar" -Report "$run\stability.csv" |
                Tee-Object -FilePath "$run\stability.txt" | Write-Output
        }
        $params=@($PSScriptRoot,$run,$sha256,$GameDir,$WorkshopDir)
        $job=$null
        try {
            if ($Workers -eq 1) { & $checks @params }
            else { $job=Start-Job -ScriptBlock $checks -ArgumentList $params }
            $slots=[Math]::Max(1,$Workers-1)
            & "$PSScriptRoot\bench.ps1" @locationArgs -Mode encounter-guards -Workers $slots -FixedWork:$FixedWork -ResumeGuards:$ResumeGuards `
                -SolverJar "$run\solver.jar" -LocalReport "$run\local-guards.csv" -Report "$run\encounter-guards.csv" |
                Tee-Object -FilePath "$run\encounter-guards.txt" | Write-Output
            if ($job) {
                Receive-Job -Job $job -Wait -ErrorAction Stop
                if ($job.State -ne 'Completed') { throw "Quick checks failed: $($job.State)" }
            }
        } finally {
            if ($job) { Remove-Job -Job $job -Force }
        }
        if ((Get-FileHash -LiteralPath "$run\solver.jar").Hash -ne $sha256) { throw 'Solver binary changed during quick' }
        $auditFlags=@()
        if ($FixedWork) { $auditFlags+='--fixed-work' }
        & python -B "$PSScriptRoot\tools\guard_baselines.py" audit $run @auditFlags
        if ($LASTEXITCODE -ne 0) { throw 'Invalid fixed battle batch' }
        Write-Host "Quick combat checks completed in $($elapsed.Elapsed)"
        if ($BaselineJar) {
            & "$PSScriptRoot\tools\deep_bench.ps1" @locationArgs -Numeric -Set smoke -Rounds 1 -Baseline $BaselineJar -Jar "$run\solver.jar" -Output "$run\paired"
        } else {
            Write-Host 'Paired smoke test not requested. Supply -BaselineJar to compare a frozen hybrid build.'
        }
        Write-Host "Reports: $run"
        return
    }
    $jobs=@(
        @{Name='guards'; Mode='guards'; Legacy=$true; Nodes=5200; BudgetMs=20000; Repeats=1},
        @{Name='resume'; Mode='complex'; Audit=$true; Strict=$true; CheckResume=$true; SliceMs=1; Nodes=5200; BudgetMs=20000; Repeats=2; SeedStep=1000},
        @{Name='boss-win'; Mode='complex'; Audit=$true; Strict=$true; RequireWin=$true; Only='boss'; SeedOffset=59000; Nodes=5200; BudgetMs=20000; Repeats=1},
        @{Name='attrition'; Mode='midfight'; Audit=$true; Only='red-lagavulin'; CheckResume=$true; SliceMs=1; Nodes=5200; BudgetMs=20000; SeedOffset=2514533; SeedStep=9013; Repeats=6}
    )
    $fixed=@(
        @{Name='complex'; Mode='complex'; Nodes=5200; BudgetMs=20000; SeedStep=1000; Repeats=5; TimeoutSeconds=600},
        @{Name='complex-independent'; Mode='complex'; Nodes=5200; BudgetMs=20000; SeedOffset=374119; SeedStep=4729; Repeats=20; TimeoutSeconds=1200},
        @{Name='field'; Mode='field'; Nodes=5200; BudgetMs=20000; SeedOffset=794177; SeedStep=8587; Repeats=10; TimeoutSeconds=1200},
        @{Name='field-extra'; Mode='field'; Nodes=5200; BudgetMs=20000; SeedOffset=1818113; SeedStep=7877; Repeats=10; TimeoutSeconds=1200},
        @{Name='sentries'; Mode='complex'; Only='sentries'; Nodes=5200; BudgetMs=20000; SeedOffset=844773; SeedStep=137; Repeats=100; TimeoutSeconds=1200},
        @{Name='midfight'; Mode='midfight'; Nodes=5200; BudgetMs=20000; SeedOffset=2514533; SeedStep=9013; Repeats=6; TimeoutSeconds=1200},
        @{Name='mixed'; Mode='battle-bench'; Nodes=5200; BudgetMs=20000; Repeats=2},
        @{Name='seed1000'; Mode='battle-bench'; Nodes=5200; BudgetMs=20000; Repeats=2; SeedOffset=1000}
    )
    $fixedOffsets=[ordered]@{holdout=77118823; validation=231963099; crosscheck=80377075; shuffle=141700810}
    if ($fixedOffsets.Contains($Suite)) {
        if ($CustomSeed -and $ChallengeSeed -ne $fixedOffsets[$Suite]) {
            throw "$Suite uses fixed offset $($fixedOffsets[$Suite]). Use -Suite challenge for a custom offset."
        }
        $ChallengeSeed=$fixedOffsets[$Suite]
    }
    $challenge=@()
    foreach ($mode in 'complex','field','midfight') {
        $challenge+=@{Name="challenge-$mode";Mode=$mode;Nodes=5200;BudgetMs=20000;SeedOffset=$ChallengeSeed;SeedStep=95047;Repeats=10;TimeoutSeconds=1200}
    }
    $varied=@()
    foreach ($mode in 'field','midfight') {
        $varied+=@{Name="varied-$mode";Mode=$mode;VaryDecks=$true;Nodes=5200;BudgetMs=20000;SeedOffset=8864027;SeedStep=32083;Repeats=10;TimeoutSeconds=1200}
    }
    $catalog=@(@{Name='catalog';Mode='catalog';Nodes=5200;BudgetMs=20000;SeedOffset=5032571;SeedStep=22147;Repeats=10;TimeoutSeconds=1200})
    if ($Suite -eq 'defaults') {
        # One process per scenario, so the baseline has no fixed node cap.
        # Balanced AB/BA order still follows the original repetition index.
        $jobs = foreach ($scenario in 'starter','elite','silent','defect','potion','boss',
                            'red-cultist','sentries','purple-nob','forced-fire') {
            $limit = if ($scenario -eq 'boss') { 20000 } else { 10000 }
            @{Name=$scenario; Mode='complex'; Only=$scenario; BudgetMs=$limit; Nodes=0;
              Repeats=5; SeedStep=1000; TimeoutSeconds=360}
        }
    }
    if ($Suite -eq 'catalog') { $jobs+=$catalog }
    if ($Suite -eq 'challenge' -or $fixedOffsets.Contains($Suite)) { $jobs+=$challenge }
    if ($Suite -eq 'varied') { $jobs+=$varied }
    if ($Suite -in @('coverage','extended')) {
        if ($Suite -eq 'extended') {
            $fixed+=$challenge+$varied+$catalog
            foreach ($label in $fixedOffsets.Keys) {
                $offsetName=$label+'Offset'
                if (!$extendedPlan.$offsetName) { continue }
                foreach ($source in $challenge) {
                    $extra=$source.Clone()
                    $extra.Name="$label-$($source.Mode)"
                    $extra.SeedOffset=[int]$extendedPlan.$offsetName
                    $fixed+=$extra
                }
            }
        }
        if ($SeparateProcesses) {
            foreach ($item in $fixed) {
                $item.Audit=$true
                $item.Against=Join-Path $ReferenceDir ($item.Name+'-040.json')
                $jobs+=$item
            }
        } else {
            $groups=foreach ($item in $fixed) {
                @($item.Name,$item.Mode,[string]$item.Only,[int]$item.Repeats,[int]$item.SeedOffset,
                  [int]$item.SeedStep,[bool]$item.VaryDecks) -join ','
            }
            $jobs+=@{Name='batch';Mode='battle-bench';Audit=$true;AuditGroups=($groups -join ';');
                Nodes=5200;BudgetMs=20000;TimeoutSeconds=1800}
        }
    }
    if ($Suite -eq 'belt') {
        # Each small JVM covers a complete grid with one candidate and two saved scores.
        $jobs = foreach ($grid in @(
            @{Name='belt';       SeedOffset=9998282;  SeedStep=9013;  Repeats=12},
            @{Name='belt-fresh'; SeedOffset=42637898; SeedStep=32083; Repeats=12},
            @{Name='belt-hold';  SeedOffset=80720664; SeedStep=40235; Repeats=24}
        )) {
            $grid.Mode='belt'
            $grid.Audit=$true
            $grid.Nodes=5200
            $grid.BudgetMs=20000
            $grid.TimeoutSeconds=480
            $grid.Against=Join-Path $ReferenceDir ($grid.Name+'-report.json')
            $grid
        }
    }
    if ($Suite -in @('complex','full')) {
        $jobs+=@(
            $fixed[0],
            @{Name='complex-time'; Mode='complex'; BudgetMs=1500; Repeats=2}
        )
    }
    if ($Suite -eq 'full') {
        foreach ($trial in 2,3) {
            $next=$fixed[0].Clone()
            $next.Name="complex-run$trial"
            $jobs+=$next
        }
        $jobs+=@(
            @{Name='time'; Mode='battle-bench'; BudgetMs=1500; Repeats=3}
        )
        $jobs+=$fixed[1..($fixed.Count-1)]
        # Measure the cost of always continuing through the native beam
        # after a verified loss. Use the very same seeds and budgets.
        foreach ($scenario in @($fixed[0],$fixed[5])) {
            $continuation=$scenario.Clone()
            $continuation.Name+='-continue'
            $continuation.ContinueNoWin=$true
            $jobs+=$continuation
        }
    }
    if ($Suite -in @('legacy','full')) {
        Write-Host 'Checking native execution, cancellation and potion policy'
        & "$PSScriptRoot\bench.ps1" @locationArgs -Mode execution-check -TimeoutSeconds 180 `
            -Legacy -SolverJar "$run\solver.jar" -Report "$run\execution.json" |
            Tee-Object -FilePath "$run\execution.txt" | Select-Object -Last 1 | Write-Output
    }
    $failed=@()
    foreach ($item in $jobs) {
        $name=$item.Name
        $item.Remove('Name')
        $extension=if ($item.Audit) {'csv'} else {'md'}
        Write-Host "Starting $name"
        try {
            $target=if ($item.AuditGroups) { $run } else { "$run\$name.$extension" }
            & "$PSScriptRoot\bench.ps1" @locationArgs @item -SolverJar "$run\solver.jar" -Report $target |
                Tee-Object -FilePath "$run\$name.txt" | Select-Object -Last 2 | Write-Output
            if ($name -eq 'attrition') {
                $minimum=@(0,3,0,6,8,4)
                foreach ($row in Import-Csv -LiteralPath "$run\attrition.csv") {
                    if ([int]$row.hp -lt $minimum[[int]$row.rep] -or
                            ($row.win -eq '0' -and ($row.path -ne 'attrition' -or $row.paused -ne '1'))) {
                        throw "Attrition regression for seed $($row.seed)"
                    }
                }
            }
        } catch {
            $failed+=$name
            Write-Warning $_.Exception.Message
        }
    }
    Write-Host "Reports: $run"
    if ($Suite -eq 'defaults') {
        & python -X utf8 -B "$PSScriptRoot\tools\default_budget.py" $run (Join-Path $ReferenceDir 'complex-040.json')
        if ($LASTEXITCODE -ne 0) { throw "Default budget verification failed. See $run" }
    }
    if ($failed.Count) { throw "Failed suites: $($failed -join ', ')" }
    if ($Suite -in @('coverage','extended')) {
        & python -B "$PSScriptRoot\tools\qualification.py" $run --suite $Suite --reference-dir $ReferenceDir
        if ($LASTEXITCODE -ne 0) { throw 'Incomplete or inconsistent coverage reports.' }
    }
    if ($Suite -in @('full','challenge','varied','catalog') -or $fixedOffsets.Contains($Suite)) {
        & python -B "$PSScriptRoot\tools\qualification.py" $run --suite $Suite
        if ($LASTEXITCODE -ne 0) { throw 'Incomplete or inconsistent paired reports.' }
    }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    $customSeed=$PSBoundParameters.ContainsKey('ChallengeSeed')
    if ($Suite -eq 'belt') {
        if (!(Test-Path -LiteralPath (Join-Path $ReferenceDir 'belt-report.json') -PathType Leaf)) {
            $sources = @(Get-ChildItem -LiteralPath $ReferenceDir -Filter 'checks-*' -Directory |
                Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'belt-report.json') -PathType Leaf })
            if ($sources.Count -ne 1) { throw 'Specify -ReferenceDir pointing to one checks-* directory with paired belt reports.' }
            $ReferenceDir=$sources[0].FullName
        }
        foreach ($name in 'belt','belt-fresh','belt-hold') {
            if (!(Test-Path -LiteralPath (Join-Path $ReferenceDir "$name-report.json") -PathType Leaf)) {
                throw "Missing belt reference $name-report.json in $ReferenceDir"
            }
        }
        Write-Host "Belt regression: 384 starts, reference $ReferenceDir"
    }
    if ($Suite -eq 'extended') { $extendedPlan=Get-ExtendedRegressionPlan $ReferenceDir }
    if ($Suite -eq 'defaults' -and !(Test-Path -LiteralPath (Join-Path $ReferenceDir 'complex-040.json'))) {
        throw 'Supply -ReferenceDir pointing to the fixed-start reports from a release.'
    }
    if ($Suite -eq 'release') {
        if (!$customSeed) { $ChallengeSeed=137420159 }
        & python -B -c "import sys; from tools import qualification as q; q.disjoint_batches(dict(challenge=int(sys.argv[1]),**{k:v[0] for k,v in q.FIXED_BATCHES.items()}))" $ChallengeSeed
        if ($LASTEXITCODE -ne 0) { throw 'Use a non-overlapping challenge grid.' }
    }
    $stress = $Suite -in @('stress','release','numeric-release')
    if ($SolverJar) {
        Write-Host "Testing supplied binary without rebuilding or rerunning source unit tests: $SolverJar"
    } else {
        & "$PSScriptRoot\build.ps1" -Test -Stress:$stress @locationArgs
    }
    & python -B -m unittest discover -s tools -p 'test_*.py'
    if ($LASTEXITCODE -ne 0) { throw 'Benchmark report tests failed.' }
    & python -B -m unittest tools.bench.test_numeric_compare tools.bench.vanilla.test_compare
    if ($LASTEXITCODE -ne 0) { throw 'Numeric comparison tests failed.' }
    if ($Suite -in @('unit','stress')) { return }
    $run = Join-Path $PSScriptRoot ('build\verify\' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8))
    $outputJar=if ($SolverJar) { $SolverJar } else { Join-Path $PSScriptRoot 'dist\SpireSolver.jar' }
    if ($Suite -eq 'numeric-release') {
        Invoke-CombatVerification -Suite quick -Run $run -Jar $outputJar
        Update-FixedVictories $run
        return
    }
    if ($Suite -ne 'release') {
        Invoke-CombatVerification -Suite $Suite -Run $run -Jar $outputJar -ChallengeSeed $ChallengeSeed `
            -CustomSeed $customSeed -ReferenceDir $ReferenceDir -ExtendedPlan $extendedPlan
        return
    }

    # Freeze one tested build. Start with the separately reserved cases.
    # Do not mix previous reports in dist into the new coverage check.
    New-Item -ItemType Directory -Path $run | Out-Null
    $snapshot=Join-Path $run 'solver.jar'
    Copy-Item -LiteralPath $outputJar -Destination $snapshot
    $digest=(Get-FileHash -LiteralPath $snapshot -Algorithm SHA256).Hash
    Set-Content -LiteralPath "$run\solver.sha256" -Encoding ASCII -Value "$digest  solver.jar"
    Write-Host "Release verification: $run | $digest"
    Invoke-CombatVerification -Suite quick -Run "$run\fixed" -Jar $snapshot
    foreach ($stage in 'shuffle','crosscheck','validation','full','challenge','holdout','varied','catalog') {
        Write-Host "Paired suite: $stage"
        Invoke-CombatVerification -Suite $stage -Run "$run\$stage" -Jar $snapshot -ChallengeSeed $ChallengeSeed
    }
    $reports=@("$run\full", '--challenge', "$run\challenge", '--varied', "$run\varied",
               '--catalog', "$run\catalog", '--holdout', "$run\holdout", '--validation', "$run\validation",
               '--crosscheck', "$run\crosscheck", '--shuffle', "$run\shuffle")
    $privateReference=Join-Path $run 'reference'
    & python -B "$PSScriptRoot\tools\release.py" @reports --references $privateReference
    if ($LASTEXITCODE -ne 0) { throw 'Paired suites were not accepted as regression inputs.' }
    $extendedPlan=Get-ExtendedRegressionPlan $privateReference
    Invoke-CombatVerification -Suite extended -Run "$run\extended" -Jar $snapshot `
        -ReferenceDir $privateReference -ExtendedPlan $extendedPlan
    $reports+=@('--coverage', "$run\extended")
    & python -B "$PSScriptRoot\tools\performance.py" @reports --out "$PSScriptRoot\PERFORMANCE.md"
    if ($LASTEXITCODE -ne 0) { throw 'Performance report validation failed.' }
    & python -B "$PSScriptRoot\tools\release.py" @reports --zip
    if ($LASTEXITCODE -ne 0) { throw 'Local package verification failed.' }
    if ((Get-FileHash -LiteralPath "$run\fixed\solver.jar").Hash -ne $digest) { throw 'Fixed checks used another binary.' }
    Update-FixedVictories "$run\fixed"
    Write-Host "Verified local release: $run"
} finally {
    Pop-Location
}
