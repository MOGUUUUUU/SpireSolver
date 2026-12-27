[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^[a-zA-Z0-9_-]+$')][string]$Name,
      [switch]$Test,[switch]$Stress,[switch]$Costs,[switch]$Native)
$ErrorActionPreference='Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $dir = (New-Item -ItemType Directory -Path "build/deep/$Name").FullName
    Copy-Item -LiteralPath src,tests,tools,resources,build.ps1,bench.ps1,verify.ps1,LICENSE,THIRD-PARTY-NOTICES.md -Destination $dir -Recurse
    & "$dir/build.ps1" -Test:$Test -Stress:$Stress *> "$dir/build.log"
    $jar = "$dir/dist/STS1-Solver.jar"
    $hash = (Get-FileHash -LiteralPath $jar).Hash
    Write-Host "$Name $hash"
    if ($Costs) {
        & ./bench.ps1 -Mode cost-world -Repeats 7 -SolverJar $jar *> "$dir/cost-world.log"
        Get-Content "$dir/cost-world.log" | Select-String 'rep=6 '
    }
    if ($Native) {
        & ./bench.ps1 -Mode execution-check -SolverJar $jar -Report "$dir/native.json" *> "$dir/native.log"
        Get-Content "$dir/native.log" -Tail 1
    }
} finally {Pop-Location}
