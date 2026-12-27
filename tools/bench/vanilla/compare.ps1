# Each side uses the same headless fixture compiled against its own frozen binary.
# Reverse the process order every round. There is no overlay of solver sources.
param(
    [Parameter(Mandatory)][string]$Baseline,
    [Parameter(Mandatory)][string]$Jar,
    [Parameter(Mandatory)][string]$Output,
    [ValidateSet('basic','challenge')][string]$Set='basic',
    [ValidateRange(0,20)][int]$Ascension=0,
    [ValidateRange(1,100)][int]$Seeds=16,
    [long]$First=73405,
    [ValidateRange(1,10)][int]$Rounds=2,
    [ValidateRange(1,60000)][int]$BudgetMs=1200,
    [switch]$Reverse
)
$ErrorActionPreference='Stop'
$dir=(New-Item -ItemType Directory -Path $Output).FullName
$bins=@{A=(Resolve-Path -LiteralPath $Baseline).Path;B=(Resolve-Path -LiteralPath $Jar).Path}
$hash=@{A=(Get-FileHash -LiteralPath $bins.A).Hash; B=(Get-FileHash -LiteralPath $bins.B).Hash}
$game="${env:ProgramFiles(x86)}\Steam\steamapps\common\SlayTheSpire\desktop-1.0.jar"
$props=@("-Dvanilla.set=$Set","-Dvanilla.asc=$Ascension","-Dvanilla.first=$First","-Dvanilla.seeds=$Seeds",
         "-Dvanilla.ms=$BudgetMs",'-Dvanilla.audit=true','-Dsts1bench.audit=true')
$manifest=[ordered]@{sha=$hash;game=(Get-FileHash $game).Hash;fixture=(Get-FileHash "$PSScriptRoot/BattleSurvey.java").Hash;
    protocol=$Set;ascension=$Ascension;first=$First;seeds=$Seeds;rounds=$Rounds;budgetMs=$BudgetMs;reverse=$Reverse.IsPresent}
$manifest | ConvertTo-Json -Depth 4 | Set-Content -Encoding utf8 "$dir/protocol.json"
for ($i=0;$i -lt $Rounds;$i++) {
    $order=if(([bool]($i%2)) -xor $Reverse.IsPresent) {'B','A'}else{'A','B'}
    foreach ($side in $order) {
        if ((Get-FileHash $bins[$side]).Hash -ne $hash[$side] -or
            (Get-FileHash "$PSScriptRoot/BattleSurvey.java").Hash -ne $manifest.fixture) {
            throw 'Binary or fixture changed during measurement'
        }
        Write-Host "$(Get-Date -Format HH:mm:ss) $Set A$Ascension round=$i side=$side"
        & "$PSScriptRoot/check.ps1" -Compiled -Entry BattleSurvey -Jar $bins[$side] -Cases all -Properties $props -Table "$dir/$i-$side.tsv" *> "$dir/$i-$side.log"
    }
}
& python -B -X utf8 "$PSScriptRoot/compare.py" $dir
if ($LASTEXITCODE) { throw "Unpaired data or regression in $dir" }
