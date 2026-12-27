# Run each side in its own private headless JVM. Reverse both orders on alternate passes.
param(
    [Parameter(Mandatory)][string]$Output,
    [Parameter(Mandatory)][string]$Jar,
    [string]$Baseline = 'build/core/final/dist/STS1-Solver.jar',
    [ValidateRange(1,12)][int]$Rounds=2,
    [ValidateSet('standard','pilot','fresh','fallback','trace','kernel','boss','smoke')][string]$Set='standard',
    [switch]$Numeric,
    [switch]$NumericBaseline,
    [switch]$Reverse,
    [string]$GameDir,
    [string]$WorkshopDir
)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    if ($NumericBaseline -and (!$Numeric -or !$PSBoundParameters.ContainsKey('Baseline'))) {
        throw 'NumericBaseline requires Numeric and an explicit frozen Baseline'
    }
    if ($Numeric -and !$PSBoundParameters.ContainsKey('Baseline')) { $Baseline='build/numeric/before.jar' }
    if ($Numeric -and $Set -eq 'trace') { throw 'Trace requires identical routes; use numeric-check for independent replay checks' }
    $dir=(New-Item -ItemType Directory -Path $Output).FullName
    $jars=@{A=(Resolve-Path $Baseline).ProviderPath; B=(Resolve-Path $Jar).ProviderPath}
    $hash=@{A=(Get-FileHash $jars.A).Hash; B=(Get-FileHash $jars.B).Hash}
    $groups=@(
        @('field',10,635271113,67121,17),
        @('midfight',10,635271113,67121,17),
        @('catalog',10,640371236,67121,10),
        @('complex',5,642071277,67121,10),
        @('belt',10,643771318,67121,8),
        @('holdout',1,812347013,71213,10)
    )
    if ($Set -eq 'smoke') {
        $groups=@(@('complex',1,642071277,67121,10),@('belt',1,643771318,67121,8))
    } elseif ($Set -eq 'pilot') {
        $groups=@(@('complex',4,212071277,67271,10),@('field',6,205271113,67271,17),@('holdout',1,882347013,71213,10))
    } elseif ($Set -eq 'fresh') {
        foreach ($g in $groups) { $g[2]+=93192157; $g[3]=54563 }
    } elseif ($Set -eq 'fallback') {
        $groups=@(@('holdout',3,812347013,71213,10),@('complex',6,642071277,67121,10))
    } elseif ($Set -eq 'kernel') {
        $groups=@(@('kernel',4,434567219,31793,15),@('holdout',4,834567219,31793,10))
    } elseif ($Set -eq 'boss') {
        $groups=,@('boss',100,782575913,180221,1)
    } elseif ($Set -eq 'trace') {
        foreach ($g in $groups) { $g[1]=1 }
    }
    $batches=foreach ($g in $groups) {
        [ordered]@{suite=$g[0];repeats=$g[1];offset=$g[2];step=$g[3];size=$g[4]}
    }
    $manifest=[ordered]@{jars=$jars;sha=$hash;rounds=$Rounds;reverse=$Reverse.IsPresent;groups=@($batches);protocol=$Set;startHp=$true;numeric=$Numeric.IsPresent;numericBaseline=$NumericBaseline.IsPresent}
    $manifest | ConvertTo-Json -Depth 5 | Set-Content -Encoding utf8 "$dir/protocol.json"
    for($r=0;$r -lt $Rounds;$r++) {
        $n=0
        foreach ($g in $batches) {
            $order=if ([bool]((($n++) + $r)%2) -xor $Reverse.IsPresent) {'B','A'}else{'A','B'}
            foreach ($id in $order) {
                $name=$g.suite
                $mode=if ($name -in 'holdout','kernel') {'catalog'}elseif ($name -eq 'boss') {'complex'}else{$name}
                $prefix="$dir/$r-$name-$id"
                Write-Host "$(Get-Date -Format HH:mm:ss) $r $name $id"
                $opts=@{
                    Mode=$mode; Audit=$true; Nodes=5200; BudgetMs=20000; SliceMs=40; TimeoutSeconds=600;
                    TimedResume=($mode -ne 'belt'); VaryDecks=($mode -in 'field','midfight');
                    Repeats=$g.repeats; SeedOffset=$g.offset; SeedStep=$g.step; SolverJar=$jars[$id];
                    Report="$prefix.csv"; CoreHoldout=($name -eq 'holdout'); Trace=($Set -eq 'trace')
                    KernelCases=($name -eq 'kernel')
                    NumericPair=$Numeric.IsPresent; ExpectNumeric=($Numeric -and ($NumericBaseline -or $id -eq 'B'))
                }
                if ($name -eq 'boss') { $opts.Only='boss' }
                if ($GameDir) { $opts.GameDir=$GameDir }
                if ($WorkshopDir) { $opts.WorkshopDir=$WorkshopDir }
                & ./bench.ps1 @opts *> "$prefix.log"
                if ($Set -eq 'trace') {
                    $work=(Get-Content "$prefix.log" -First 1).Replace('Harness directory ','')
                    $log=Join-Path $work 'home/sts1-battle-solver/solver.log'
                    Select-String -Path $log -Encoding utf8 -Pattern ' INFO TRACE ' | ForEach-Object {
                        $_.Line -replace '^.*? INFO TRACE ',''
                    } | Set-Content "$prefix.trace" -Encoding utf8
                }
            }
        }
    }
    & python -X utf8 -B tools/deep_compare.py $dir *> "$dir/summary.txt"
    if ($LASTEXITCODE -ne 0) {Get-Content "$dir/summary.txt" -Tail 20; throw 'Pair validation failed'}
    Get-Content "$dir/summary.txt" | Select-Object -First 12
} finally {Pop-Location}

