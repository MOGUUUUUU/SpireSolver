param(
    [string]$Jar='dist/STS1-Solver-Numeric.jar',
    [string]$Entry='VanillaCheck',
    [string]$Cases='',
    [string[]]$Properties=@(),
    [string]$Table,
    [switch]$Compiled, [switch]$RawDiscovery, [switch]$CompileOnly,
    [string]$GameDir="${env:ProgramFiles(x86)}\Steam\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir="${env:ProgramFiles(x86)}\Steam\steamapps\workshop\content\646570"
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/../../..").Path
$artifact=(Resolve-Path -LiteralPath $Jar).Path
$game=$GameDir
$work=(New-Item -ItemType Directory "$root/build/vanilla/$Entry/$([Guid]::NewGuid().ToString('N').Substring(0,10))").FullName
$homeDir="$work\home"
$tmpDir="$work\temp"
New-Item -ItemType Directory $homeDir,$tmpDir | Out-Null
$cp="$work;$artifact;$game\desktop-1.0.jar;$WorkshopDir\1605060445\ModTheSpire.jar;$WorkshopDir\1605833019\BaseMod.jar"
Write-Output "Vanilla run $work"
[IO.File]::WriteAllText("$work\run.json","{}")
$exec=Get-Content -Raw -Encoding UTF8 "$root/tools/bench/ExecutionCheck.java"
$cut=$exec.IndexOf("return p;", $exec.IndexOf("static AbstractPlayer room(Synthetic.Spec spec,int expectedHand)"))
if($cut -lt 0) { throw "ExecutionCheck.room missing" }
if ($Table -and ($Entry -ne 'BattleSurvey' -or (Test-Path -LiteralPath $Table))) {
    throw 'Table requires BattleSurvey and a new destination'
}
if ($Entry -notmatch '^[a-zA-Z][a-zA-Z0-9]*$') { throw 'Invalid test entry' }
$exec=$exec.Substring(0,$cut)+"return p; } public static void run() throws Exception { $Entry.run(); } }"
[IO.File]::WriteAllText("$work\ExecutionCheck.java",$exec)
$sources=@("$work\ExecutionCheck.java", "$root/tools/bench/BenchBoot.java")
if($Entry -ne 'BattleSurvey') { $sources+="$PSScriptRoot/VanillaCheck.java" }
else { $sources+="$PSScriptRoot/VanillaSampling.java" }
if ($Entry -match '^(Card|Enemy|Item)') { $sources+=(Get-ChildItem "$PSScriptRoot/$($Matches[1])*.java").FullName }
elseif($Entry -ne 'VanillaCheck') { $sources+="$PSScriptRoot/$Entry.java" }
if(!$Compiled) {
    $src="$root/src/main/java/sts1solver"
    $sources+=(Get-ChildItem "$src/fast/vanilla/*.java").FullName
    $sources+=(Get-ChildItem "$src/search/Vanilla*.java" | Where-Object Name -ne 'VanillaReplay.java').FullName
    $sources+="$src/fast/CombatRng.java"
    $sources+="$src/fast/SlimeTurns.java"
    $sources+="$src/drive/Driver.java"
    $sources+="$src/mirror/DiscoveryRandom.java"
    if(Test-Path "$src/mirror/VanillaRewards.java") { $sources+="$src/mirror/VanillaRewards.java" }
}
& javac '-J-XX:+UseSerialGC' '-J-XX:TieredStopAtLevel=1' -proc:none -source 8 -target 8 -encoding UTF-8 -cp $cp -d $work $sources
if($LASTEXITCODE) { throw 'compile failed' }
if ($CompileOnly) { return }
$argv=(@('-Xms256m','-Xmx1536m','-XX:+UseSerialGC','-Djava.awt.headless=true','-Dfile.encoding=UTF-8',"-Duser.home=$homeDir","-Djava.io.tmpdir=$tmpDir",
        "-Dsts1bench.discovery=$(!$RawDiscovery)","-Dvanilla.cases=$Cases") + $Properties + @('-cp',$cp,'BenchBoot','execution-check')) | ForEach-Object { '"' + $_ + '"' }
$saved=@($env:USERPROFILE,$env:LOCALAPPDATA,$env:APPDATA,$env:TEMP,$env:TMP)
try {
    $env:USERPROFILE=$homeDir; $env:LOCALAPPDATA=$homeDir; $env:APPDATA=$homeDir; $env:TEMP=$tmpDir; $env:TMP=$tmpDir
    $child=Start-Process -FilePath "$game\jre\bin\java.exe" -WindowStyle Hidden -WorkingDirectory $work -PassThru -ArgumentList $argv -RedirectStandardOutput "$work\stdout.log" -RedirectStandardError "$work\stderr.log"
} finally {
    $env:USERPROFILE,$env:LOCALAPPDATA,$env:APPDATA,$env:TEMP,$env:TMP=$saved
}
$child.WaitForExit()
Get-Content -Encoding UTF8 "$work\stderr.log" -Tail 30
$logFile="$homeDir\sts1-battle-solver\solver.log"
if ($child.ExitCode -or !(Select-String -Path $logFile -SimpleMatch 'HARNESS complete' -Quiet)) {
    Get-Content -Encoding UTF8 $logFile -Tail 16
    throw "failed $work"
}
Get-Content -Encoding UTF8 $logFile | Where-Object { $_ -match 'INFO (VANILLA|ITEM|CARD|ENEMY|HARNESS complete)' }
Get-Content -Encoding UTF8 "$work\stdout.log" -Tail 16
if ($Table) { Copy-Item -LiteralPath "$work\survey.tsv" -Destination $Table -ErrorAction Stop }
