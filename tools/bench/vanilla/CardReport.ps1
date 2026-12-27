[CmdletBinding(DefaultParameterSetName='Run')]
param(
    [Parameter(Mandatory,ParameterSetName='Run')][string]$Jar,
    [Parameter(ParameterSetName='Run')][ValidateRange(1,2147483647)][int]$BudgetMs=400,
    [Parameter(Mandatory,ParameterSetName='Existing')][string]$BaseRun,
    [Parameter(Mandatory,ParameterSetName='Existing')][string]$PlusRun,
    [string]$OutputFile="$PSScriptRoot/../../../docs/benchmarks/vanilla-cards.csv"
)
$ErrorActionPreference='Stop'
$seeds=@{base=73405;plus=1842237}

function Invoke-CardReportBatch([string]$Batch) {
    $properties=@("-Dcards.seed=$($seeds[$Batch])", "-Dcards.plus=$($Batch -eq 'plus')", "-Dvanilla.ms=$BudgetMs")
    $lines=& "$PSScriptRoot/check.ps1" -Entry CardSurvey -Compiled -Jar $Jar -Properties $properties
    $lines | Where-Object { $_ -match '^Vanilla run |INFO CARD (SURVEY|FAIL)' } | ForEach-Object { Write-Host $_ }
    $start=$lines | Where-Object { $_ -like 'Vanilla run *' } | Select-Object -First 1
    if (!$start) { throw "CardSurvey did not provide a directory for $Batch" }
    $start.Substring('Vanilla run '.Length)
}

if ($PSCmdlet.ParameterSetName -eq 'Run') {
    $Jar=(Resolve-Path -LiteralPath $Jar).Path
    $hash=(Get-FileHash -Algorithm SHA256 -LiteralPath $Jar).Hash
    $BaseRun=Invoke-CardReportBatch base
    $PlusRun=Invoke-CardReportBatch plus
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $Jar).Hash -ne $hash) { throw 'Solver JAR changed between runs' }
    Write-Host "Solver SHA256 $hash budgetMs=$BudgetMs"
}

# A case is a physical card except the three Wish options, which are matched on the choice screen.
$dirs=@{base=$BaseRun;plus=$PlusRun}
$base=@{}
$rows=foreach ($batch in 'base','plus') {
    $dir=$dirs[$batch]
    if (!(Test-Path -LiteralPath "$dir/completed" -PathType Leaf)) { throw "Incomplete CardSurvey in $dir" }
    $data=@(Import-Csv -LiteralPath "$dir/survey-cards.tsv" -Encoding UTF8 -Delimiter ([char]9))
    if ($data.Count -ne 370) { throw "Expected 370 cards in $dir" }
    $seen=@{}
    $offered=0
    foreach ($r in $data) {
        $k=[int]$r.kind
        if ($k -ne ($seen.Count+1) -or !$r.id -or $seen.ContainsKey($r.id)) { throw "Unordered or duplicate card $k in $dir" }
        $seen[$r.id]=$true
        if ($batch -eq 'base') { $base[$k]=$r }
        if ($r.id -cne $base[$k].id -or $r.hero -cne $base[$k].hero -or !$r.hero -or
            $r.seed -ne [string]$seeds[$batch] -or $r.batch -ne $batch) { throw "Unexpected case $k in $dir" }
        if ($r.status -ne 'verified' -or $r.verified -ne 'true' -or $r.native -ne '0' -or [int]$r.actions -le 0) {
            throw "Unverified or non-numeric solution for $($r.id) in $dir"
        }
        foreach ($field in 'upgraded','clicked','wishOffered','wishSelected') {
            if ($r.$field -notin 'true','false') { throw "Invalid $field for $($r.id) in $dir" }
        }
        $option=$r.id -in 'BecomeAlmighty','FameAndFortune','LiveForever'
        if ($option -ne ($r.wishOffered -eq 'true') -or ($option -and $r.clicked -eq 'true') -or
            (!$option -and $r.wishSelected -eq 'true')) { throw "Unexpected Wish result for $($r.id) in $dir" }
        if ($option) { $offered++ }
        [pscustomobject][ordered]@{
            caseId=('{0}-{1:D3}' -f $batch,$k)
            kind=$k
            id=$r.id
            hero=$r.hero
            batch=$r.batch
            seed=$r.seed
            upgraded=$r.upgraded
            used=($r.clicked -eq 'true' -or $r.wishSelected -eq 'true').ToString().ToLowerInvariant()
            clicked=$r.clicked
            wishOffered=$r.wishOffered
            wishSelected=$r.wishSelected
            verified=$r.verified
            path=$r.path
            turns=$r.turns
            actions=$r.actions
            windows=$r.windows
        }
    }
    $upgraded=@($data | Where-Object upgraded -eq 'true').Count
    if ($offered -ne 3 -or $upgraded -ne $(if ($batch -eq 'base') { 0 } else { 352 })) {
        throw "Unexpected Wish or upgrade coverage in $dir"
    }
}

$rows | Export-Csv -LiteralPath $OutputFile -Encoding UTF8 -NoTypeInformation
foreach ($batch in 'base','plus') {
    $cases=@($rows | Where-Object batch -eq $batch)
    $clicked=@($cases | Where-Object clicked -eq 'true').Count
    $choices=($cases | Where-Object wishSelected -eq 'true').id -join ','
    $multi=@($cases | Where-Object { [int]$_.turns -gt 1 }).Count
    $actions=($cases | Measure-Object actions -Sum).Sum
    $windows=($cases | Measure-Object windows -Sum).Sum
    Write-Output "$batch verified=$($cases.Count) clicked=$clicked wishSelected=$choices multi=$multi actions=$actions windows=$windows"
}
$unique=@($rows | Where-Object clicked -eq 'true' | Select-Object -ExpandProperty id -Unique).Count
Write-Output "Distinct clicked IDs=$unique rows=$($rows.Count) file=$OutputFile"
