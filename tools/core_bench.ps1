param([Parameter(Mandatory)][string]$Output,[switch]$Build,[switch]$History,[switch]$Quality,[switch]$Reverse,[string]$Jar)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
    $dir=(New-Item -ItemType Directory -Path $Output).FullName
    $old="$root\build\math14\dist\STS1-Solver.jar"
    if ((Get-FileHash $old).Hash -ne 'EC49B07FCDE7CB31447F63B13EB9E83ED5E1259ACB39083ECFB5CC412A389CE0') {throw 'Unexpected baseline'}
    if ($Build) {
        Copy-Item src,tests,tools,resources,build.ps1,bench.ps1,LICENSE,THIRD-PARTY-NOTICES.md $dir -Recurse
        & "$dir\build.ps1" -Test *> "$dir\build.log"
    }
    $new=if ($Build) {"$dir\dist\SpireSolver.jar"} elseif ($Jar) {$Jar} else {"$root\build\core\final\dist\STS1-Solver.jar"}
    $common=@{Nodes=5200;BudgetMs=20000;TimeoutSeconds=480}
    if ($Quality) {
        & ./bench.ps1 -Mode execution-check -SolverJar $new *> "$dir\native.log"
        & ./bench.ps1 @common -Mode complex -Audit -CheckResume -Repeats 5 -SliceMs 1 -SolverJar $new -Report "$dir\resume.csv" *> "$dir\resume.log"
        $groups='varied-field,field,,10,317500061,49811,true;varied-midfight,midfight,,10,317500061,49811,true;catalog,catalog,,10,418302481,74353,false;complex,complex,,5,513229573,34919,false'
        New-Item -ItemType Directory "$dir\quality" | Out-Null
        & ./bench.ps1 @common -Audit -AuditGroups $groups -SolverJar $new -Report "$dir\quality" *> "$dir\quality.log"
        & python -X utf8 -B tools/core_compare.py $dir $new --quality
        if ($LASTEXITCODE) {throw 'Quality regression'}
    }
    if ($History) {
        & ./bench.ps1 @common -Mode field -VaryDecks -Repeats 2 -SeedOffset 635271113 -SeedStep 67121 -SolverJar $old -Report "$dir\history.md"
    }
    $jars=@{M=$old;C=$new}
    $index=0
    foreach ($mode in 'field','midfight','catalog','complex','belt') {
        $order=if([bool]($index++%2) -xor $Reverse.IsPresent){'C','M'}else{'M','C'}
        $count=if($mode -eq 'complex'){5}else{10}
        $seed=if($mode -in 'field','midfight'){635271113}else{635271113+1700041*$index}
        foreach ($id in $order) {
            Write-Host "$mode $id $(Get-Date)"
            & ./bench.ps1 @common -Mode $mode -Audit -TimedResume:($mode -ne 'belt') -VaryDecks:($mode -in 'field','midfight') -Repeats $count -SeedOffset $seed -SeedStep 67121 -SolverJar $jars[$id] -Report "$dir/$mode-$id.csv" *> "$dir/$mode-$id.log"
        }
    }
    & python -X utf8 -B tools/core_compare.py $dir $new
    if ($LASTEXITCODE) {throw 'Comparison failed'}
} finally {Pop-Location}

