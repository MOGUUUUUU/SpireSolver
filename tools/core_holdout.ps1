param([switch]$Reverse,[Parameter(Mandatory)][string]$Output,[string]$Jar='build/core/final/dist/STS1-Solver.jar')
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $dir=(New-Item -ItemType Directory -Path $Output).FullName
    $jars=@{M='build/math14/dist/STS1-Solver.jar';C=$Jar}
    $order=if($Reverse){"C","M"}else{"M","C"}
    foreach ($id in $order) {
        & ./bench.ps1 -Mode catalog -CoreHoldout -Audit -TimedResume -Nodes 5200 -BudgetMs 20000 -Repeats 1 -SeedOffset 812347013 -SeedStep 71213 -SolverJar $jars[$id] -Report "$dir/holdout-$id.csv" *> "$dir/holdout-$id.log"
    }
    & python -X utf8 -B tools/core_compare.py $dir $Jar --holdout
    if ($LASTEXITCODE) {throw 'Holdout failed'}
} finally {Pop-Location}


