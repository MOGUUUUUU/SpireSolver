# Two independent baselines. The user-facing preview measures coverage
# changes. The first general build already accepts the challenge decks.
param(
    [Parameter(Mandatory)][string]$Output,
    [Parameter(Mandatory)][string]$Jar,
    [Parameter(Mandatory)][string]$Preview,
    [Parameter(Mandatory)][string]$PlannerBefore,
    [ValidateRange(1,10)][int]$Rounds=2,
    [ValidateRange(1,100)][int]$Seeds=16,
    [ValidateRange(1,60000)][int]$BudgetMs=2200,
    [ValidateSet('basic','a20','a0','standard','fresh','kernel','boss')]
    [string[]]$Sets=@('a20','basic','a0','standard','fresh','kernel','boss')
)
$ErrorActionPreference='Stop'
$dest=(New-Item -ItemType Directory -Path $Output).FullName
$bins=@{Jar=(Resolve-Path -LiteralPath $Jar).Path;Preview=(Resolve-Path -LiteralPath $Preview).Path;
    PlannerBefore=(Resolve-Path -LiteralPath $PlannerBefore).Path}
$sha=@{}
foreach($key in $bins.Keys){$sha[$key]=(Get-FileHash -LiteralPath $bins[$key]).Hash}
function Assert-FrozenBinaries {
    foreach($key in $bins.Keys) {
        if((Get-FileHash -LiteralPath $bins[$key]).Hash -ne $sha[$key]){throw "Changed binary: $key"}
    }
}
$sha | ConvertTo-Json | Set-Content -Encoding utf8 "$dest/binaries.json"
$errors=@()
foreach($label in $Sets){
    Assert-FrozenBinaries
    $out=Join-Path $dest $label
    Write-Output "$(Get-Date -Format HH:mm:ss) Starting $label"
    try {
        if($label -in 'basic','a20','a0'){
            $mode=if($label -eq 'basic'){'basic'}else{'challenge'}
            $a=if($label -eq 'a20'){20}else{0}
            $base=if($label -eq 'basic'){$bins.Preview}else{$bins.PlannerBefore}
            & "$PSScriptRoot/compare.ps1" -Output $out -Jar $bins.Jar -Baseline $base -Rounds $Rounds -Seeds $Seeds -Set $mode -Ascension $a -BudgetMs $BudgetMs *> "$out.log"
        }else{
            & "$PSScriptRoot/../../deep_bench.ps1" -Numeric -NumericBaseline -Output $out -Jar $bins.Jar -Baseline $bins.Preview -Set $label -Rounds $Rounds *> "$out.log"
        }
        Write-Output "$(Get-Date -Format HH:mm:ss) Passed $label"
    }catch{
        $errors+=$label
        Write-Output "Failed $label $($_.Exception.Message)"
    }
    Assert-FrozenBinaries
}
if($errors.Count){throw "Failed sets: $($errors -join ', ')"}
