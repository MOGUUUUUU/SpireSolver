param(
    [string]$Jar='dist/SpireSolver.jar',
    [ValidateSet('roll','turn','hit','special','edge','powers','groups','all')][string]$Mode='all',
    [int]$From=0,[int]$To=20,
    [string]$Ids='',
    [int]$Rolls=100,[int]$Turns=10,[int]$Seed=71359,
    [switch]$Local
)
$ErrorActionPreference='Stop'
if ($From -lt 0 -or $To -gt 20 -or $From -gt $To -or $Rolls -lt 1 -or $Turns -lt 1) { throw 'Invalid comparison range' }
$root=(Resolve-Path "$PSScriptRoot/../../..").Path
$artifact=(Resolve-Path -LiteralPath $Jar).Path
$steam="${env:ProgramFiles(x86)}\Steam\steamapps"
$game="$steam\common\SlayTheSpire"
$work=(New-Item -ItemType Directory "$root/build/vanilla/enemy/$([Guid]::NewGuid().ToString('N').Substring(0,10))").FullName
$cp="$work;$artifact;$game\desktop-1.0.jar;$steam\workshop\content\646570\1605060445\ModTheSpire.jar;$steam\workshop\content\646570\1605833019\BaseMod.jar"
Write-Output "Enemy run $work"
# Isolate the fixture builder from the unrelated execution-check suites.
$exec=Get-Content -Raw -Encoding UTF8 "$root/tools/bench/ExecutionCheck.java"
$cut=$exec.IndexOf("return p;", $exec.IndexOf("static AbstractPlayer room(Synthetic.Spec spec,int expectedHand)"))
if($cut -lt 0) { throw "ExecutionCheck.room missing" }
$exec=$exec.Substring(0,$cut)+"return p; } public static void run() throws Exception { EnemyCheck.run(); } }"
[IO.File]::WriteAllText("$work\ExecutionCheck.java",$exec)
$sources=@("$work\ExecutionCheck.java","$root/tools/bench/BenchBoot.java")
$sources+=(Get-ChildItem "$PSScriptRoot/Enemy*.java" | Where-Object {
    $_.Name -notin @('EnemyRouteCheck.java','EnemyBossCheck.java')
}).FullName
if ($Local) {
    $sources+=(Get-ChildItem "$root/src/main/java/sts1solver/fast/vanilla/*.java").FullName
    $sources+=(Get-ChildItem "$root/src/main/java/sts1solver/search/Vanilla*Snapshot.java").FullName
    $sources+="$root/src/main/java/sts1solver/search/VanillaCompare.java"
    $sources+="$root/src/main/java/sts1solver/fast/CombatRng.java"
    $sources+="$root/src/main/java/sts1solver/fast/SlimeTurns.java"
    $sources+="$root/src/main/java/sts1solver/drive/Driver.java"
    $sources+="$root/src/main/java/sts1solver/mirror/VanillaRewards.java"
}
& javac '-J-XX:+UseSerialGC' '-J-XX:TieredStopAtLevel=1' -proc:none -source 8 -target 8 -encoding UTF-8 -cp $cp -d $work $sources
if($LASTEXITCODE) { throw 'EnemyCheck compilation failed' }

# Keep each native JVM below 2,000 fixture rooms. Synthetic rooms allocate
# renderer assets that a headless game does not release between encounters.
# All batches load the exact same compiled classes and solver jar.
$span=if ($Mode -eq 'all' -and (!$Ids -or $Ids.Split(',').Count -gt 12)) { 5 } else { 21 }
$rooms=0; $rollsDone=0; $steps=0; $unordered=0
for($low=$From; $low -le $To; $low+=$span) {
    $high=[Math]::Min($low+$span-1,$To)
    $run=if ($span -gt $To-$From) { $work } else { "$work\A$low-A$high" }
    $homeDir="$run\home"
    $tmpDir="$run\temp"
    New-Item -ItemType Directory $homeDir,$tmpDir -Force | Out-Null
    [IO.File]::WriteAllText("$run\run.json","{}")
    $argv=@('-Xms256m','-Xmx1536m','-XX:+UseSerialGC','-Djava.awt.headless=true','-Dfile.encoding=UTF-8',
            "-Duser.home=$homeDir","-Djava.io.tmpdir=$tmpDir","-Denemy.mode=$Mode","-Denemy.from=$low","-Denemy.to=$high",
            "-Denemy.ids=$Ids","-Denemy.rolls=$Rolls","-Denemy.turns=$Turns","-Denemy.seed=$Seed",'-cp',$cp,'BenchBoot','execution-check') | ForEach-Object { '"' + $_ + '"' }
    $saved=@($env:USERPROFILE,$env:LOCALAPPDATA,$env:APPDATA,$env:TEMP,$env:TMP)
    try {
        $env:USERPROFILE=$homeDir; $env:LOCALAPPDATA=$homeDir; $env:APPDATA=$homeDir; $env:TEMP=$tmpDir; $env:TMP=$tmpDir
        $child=Start-Process -FilePath "$game\jre\bin\java.exe" -WindowStyle Hidden -WorkingDirectory $run -PassThru -ArgumentList $argv -RedirectStandardOutput "$run\stdout.log" -RedirectStandardError "$run\stderr.log"
    } finally {
        $env:USERPROFILE,$env:LOCALAPPDATA,$env:APPDATA,$env:TEMP,$env:TMP=$saved
    }
    $child.WaitForExit()
    $logFile="$homeDir\sts1-battle-solver\solver.log"
    $log=if(Test-Path $logFile) { Get-Content -Encoding UTF8 $logFile } else { @() }
    $log | Where-Object { $_ -match 'INFO (ENEMY |HARNESS complete)' }
    $summary=$log | Where-Object { $_ -match 'INFO ENEMY mode=' } | Select-Object -Last 1
    if ($child.ExitCode -or !($log -match 'HARNESS complete') -or
            !($summary -match 'rooms=(\d+) rolls=(\d+) .*comparedSteps=(\d+) unorderedEthereal=(\d+) failed=0$')) {
        Get-Content -Encoding UTF8 "$run\stderr.log" -Tail 18
        $log | Select-Object -Last 16
        throw "Enemy comparison failed in $run"
    }
    $rooms+=[int]$Matches[1]
    $rollsDone+=[int]$Matches[2]
    $steps+=[int]$Matches[3]
    $unordered+=[int]$Matches[4]
}
Write-Output "ENEMY complete A$From..$To rooms=$rooms rolls=$rollsDone comparedSteps=$steps unorderedEthereal=$unordered"
