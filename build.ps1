<#
.SYNOPSIS
    Build dist\SpireSolver.jar against a local Steam installation. Does not install the mod.
.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1 -Test
.EXAMPLE
    .\build.ps1 -Jdk 'C:\Java\jdk8' -SteamDir 'D:\SteamLibrary'
.EXAMPLE
    .\build.ps1 -KernelOnly -Test
    Build and test dist\STS1-CombatKernel.jar with just the JDK.
#>
[CmdletBinding()]
param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$SteamDir = "${env:ProgramFiles(x86)}\Steam",
    [string]$GameDir = "$SteamDir\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir = "$SteamDir\steamapps\workshop\content\646570",
    [switch]$Test,
    [switch]$Stress,
    [switch]$KernelOnly
)

$ErrorActionPreference = 'Stop'
if (-not $Jdk) {
    $compiler = Get-Command javac.exe -ErrorAction SilentlyContinue
    if (-not $compiler) { throw 'Set JAVA_HOME or pass -Jdk with the path to a JDK (8 or newer).' }
    $Jdk = Split-Path -Parent (Split-Path -Parent $compiler.Source)
}
$javac = Join-Path $Jdk 'bin\javac.exe'
$java = Join-Path $Jdk 'bin\java.exe'
$jar = Join-Path $Jdk 'bin\jar.exe'
$libraries = @()
if (!$KernelOnly) {
    $libraries = @(
        (Join-Path $GameDir 'desktop-1.0.jar')
        (Join-Path $WorkshopDir '1605060445\ModTheSpire.jar')
        (Join-Path $WorkshopDir '1605833019\BaseMod.jar')
    )
}
foreach ($file in @($javac, $java, $jar) + $libraries) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing build dependency: $file" }
}

# The game runs on Java 8. JDK 9+ has a module image and supports --release.
$target = @('-source', '8', '-target', '8')
if (Test-Path -LiteralPath (Join-Path $Jdk 'lib\modules')) { $target = @('--release', '8') }

function Compile-SolverJava {
    param([System.IO.FileInfo[]]$Sources, [string]$ClassPath, [string]$OutputDir)
    if (-not $Sources.Count) { throw "No Java files found for $OutputDir" }
    New-Item -ItemType Directory -Path $OutputDir | Out-Null
    # Short relative paths and an argument file avoid the Windows command-line length limit.
    $paths = foreach ($source in $Sources) {
        '"' + $source.FullName.Substring($PSScriptRoot.Length + 1).Replace('\', '/') + '"'
    }
    $argsFile = Join-Path $work 'sources.txt'
    [IO.File]::WriteAllLines($argsFile, [string[]]$paths, [Text.Encoding]::Default)
    & $javac '-J-Duser.language=en' @target -encoding UTF-8 -proc:none -cp $ClassPath -d $OutputDir "@$argsFile"
    if ($LASTEXITCODE -ne 0) { throw "javac failed ($LASTEXITCODE)" }
}

$work = Join-Path $PSScriptRoot ('build\' + [guid]::NewGuid().ToString('N'))
$classes = Join-Path $work 'classes'
$name = if ($KernelOnly) { 'STS1-CombatKernel.jar' } else { 'SpireSolver.jar' }
$staged = Join-Path $work $name
$output = Join-Path $PSScriptRoot "dist\$name"
Push-Location -LiteralPath $PSScriptRoot
try {
    $sourceRoot = if ($KernelOnly) { 'src\main\java\sts1solver\fast' } else { 'src\main\java' }
    $sources = Get-ChildItem -LiteralPath $sourceRoot -Filter '*.java' -Recurse -File
    # In standalone mode the class path is the new, empty output directory.
    # Never let the working directory or CLASSPATH supply game classes.
    $compilePath = if ($KernelOnly) { $classes } else { $libraries -join ';' }
    Compile-SolverJava $sources $compilePath $classes
    if (!$KernelOnly) {
        Copy-Item -Path 'resources\*' -Destination $classes -Recurse
        # The mod reads its version by a unique name to avoid picking up another mod's metadata.
        $manifest = Get-Content -LiteralPath 'resources\ModTheSpire.json' -Raw -Encoding UTF8 | ConvertFrom-Json
        if (-not $manifest.version) { throw 'Missing version in ModTheSpire.json' }
        Set-Content -LiteralPath "$classes\sts1-engine-solver.version" -Value $manifest.version -Encoding ASCII -NoNewline
    }
    Copy-Item -LiteralPath 'LICENSE', 'THIRD-PARTY-NOTICES.md' -Destination $classes
    # jar on JDK 8 has no --date flag. Normalize only this staging tree.
    # A stable JAR lets a new build use the exact digest recorded by verify.
    $metadata = Join-Path $classes 'META-INF'
    New-Item -ItemType Directory -Path $metadata -Force | Out-Null
    $manifestPath = Join-Path $metadata 'MANIFEST.MF'
    if (-not (Test-Path -LiteralPath $manifestPath)) {
        Set-Content -LiteralPath $manifestPath -Encoding ASCII -NoNewline -Value "Manifest-Version: 1.0`r`n`r`n"
    }
    $archiveTime = [DateTime]::new(2000, 1, 1)
    Get-ChildItem -LiteralPath $classes -Recurse -Force | ForEach-Object { $_.LastWriteTime = $archiveTime }
    $jarSources = @('-C', $classes, 'META-INF')
    foreach ($item in Get-ChildItem -LiteralPath $classes -Force | Sort-Object Name) {
        if ($item.Name -ne 'META-INF') { $jarSources += @('-C', $classes, $item.Name) }
    }
    & $jar cMf $staged @jarSources
    if ($LASTEXITCODE -ne 0) { throw "jar failed ($LASTEXITCODE)" }
    $entries = & $jar tf $staged
    $requiredEntries = @('META-INF/MANIFEST.MF', 'LICENSE', 'THIRD-PARTY-NOTICES.md',
            'sts1solver/fast/TurnCatalog.class', 'sts1solver/fast/CombatKernel.class',
            'sts1solver/fast/PhaseKernel.class', 'sts1solver/fast/CombatRng.class',
            'sts1solver/fast/vanilla/BattlePlanner.class', 'sts1solver/fast/vanilla/Combat.class',
            'sts1solver/fast/vanilla/CardRules.class', 'sts1solver/fast/vanilla/ItemRules.class',
            'sts1solver/fast/vanilla/EnemyRules.class')
    if (!$KernelOnly) {
        $requiredEntries += @('ModTheSpire.json', 'sts1-engine-solver.version',
                'sts1solver/SolverMod.class', 'static-mutable.txt')
    }
    foreach ($required in $requiredEntries) {
        if ($entries -cnotcontains $required) { throw "Missing jar entry: $required" }
    }

    if ($Test -or $Stress) {
        $tests = Get-ChildItem -LiteralPath 'tests' -Filter '*.java' -Recurse -File | Sort-Object FullName
        if ($KernelOnly) {
            # CombatRngTest compares to the game classes in the main build.
            $tests = $tests | Where-Object {
                $_.Name -ne 'CombatRngTest.java' -and
                    (Select-String -LiteralPath $_.FullName -Pattern '^package sts1solver\.fast(\.vanilla)?;' -Quiet)
            }
        }
        $testClasses = Join-Path $work 'tests'
        $testPath = (@($staged) + $libraries) -join ';'
        Compile-SolverJava $tests $testPath $testClasses
        $count = 0
        foreach ($file in $tests) {
            $source = Get-Content -LiteralPath $file.FullName -Encoding UTF8 -Raw
            if ($source -cnotmatch '\bpublic\s+static\s+void\s+main\s*\(') { continue }
            $class = $file.BaseName
            if ($source -cmatch '(?m)^\s*package\s+([\w.]+)\s*;') { $class = $Matches[1] + '.' + $class }
            Write-Host "Testing $class"
            $stressOptions = @()
            if ($class -eq 'sts1solver.search.Sentry3118') {
                # Quick builds replay the witness. Enumerate both bounds in stress and release.
                if ($Stress) { $stressOptions = @('-Xmx768m') }
                else { $stressOptions = @('-Dsts1test.witnessOnly=true') }
            } elseif ($Stress -and $class -eq 'sts1solver.fast.DuelDifferentialTest') {
                $stressOptions = @('-Xmx896m','-Dsts1solver.duelCases=30000')
            } elseif ($Stress -and $class -eq 'sts1solver.fast.TurnPlannerTest') {
                $stressOptions = @('-Xmx768m','-Dsts1solver.attritionCases=48000')
            } elseif ($Stress -and $class -eq 'sts1solver.fast.GroupTransitionTest') {
                $stressOptions = @('-Xmx896m','-Dsts1solver.groupCases=2400')
            }
            & $java '-Djava.awt.headless=true' '-Dfile.encoding=UTF-8' @stressOptions -ea -cp "$testClasses;$testPath" $class
            if ($LASTEXITCODE -ne 0) { throw "$class failed ($LASTEXITCODE)" }
            $count++
        }
        if (-not $count) { throw 'No public static void main methods found under tests.' }
        Write-Host "Passed $count test programs"
    }
    New-Item -ItemType Directory -Path 'dist' -Force | Out-Null
    Copy-Item -LiteralPath $staged -Destination $output -Force
    Write-Host "Built $output"
} finally {
    Pop-Location
    # Clean only this invocation's GUID directory directly inside the project's build folder.
    if (Test-Path -LiteralPath $work) {
        $resolved = (Resolve-Path -LiteralPath $work).ProviderPath
        if ((Split-Path -Parent $resolved) -eq (Join-Path $PSScriptRoot 'build') -and
            (Split-Path -Leaf $resolved) -match '^[0-9a-f]{32}$') {
            Remove-Item -LiteralPath $resolved -Recurse -Force
        }
    }
}
