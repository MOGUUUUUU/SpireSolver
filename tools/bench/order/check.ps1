param(
    [Parameter(Mandatory=$true)][string]$Jar,
    [int]$Repeat=2, [int]$BudgetMs=1500, [switch]$Execution, [switch]$LocalExecution, [switch]$Drinks, [switch]$Statuses,
    [string]$Cases='purity1,purity2,ordered,reordered,forethought'
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/../../..").Path
$artifact=(Resolve-Path -LiteralPath $Jar).Path
$steam="${env:ProgramFiles(x86)}\Steam\steamapps"
$game="$steam\common\SlayTheSpire"
$work=(New-Item -ItemType Directory "$root/build/numeric/order/$([Guid]::NewGuid().ToString('N').Substring(0,10))").FullName
$homeDir="$work\home"
$tmpDir="$work\temp"
New-Item -ItemType Directory $homeDir,$tmpDir | Out-Null
$cp="$work;$artifact;$game\desktop-1.0.jar;$steam\workshop\content\646570\1605060445\ModTheSpire.jar;$steam\workshop\content\646570\1605833019\BaseMod.jar"
Write-Output "Order run $work"
[IO.File]::WriteAllText("$work\run.json","{}")
# Use the same room bootstrap on both sides, including archived solvers
# that predate the newer execution checks.
$exec=Get-Content -Raw -Encoding UTF8 "$root/tools/bench/ExecutionCheck.java"
$cut=$exec.IndexOf("return p;", $exec.IndexOf("static AbstractPlayer room(Synthetic.Spec spec,int expectedHand)"))
if($cut -lt 0) { throw "ExecutionCheck.room missing" }
$extra=if ($Drinks) { "DrinkCheck.run();" } else { "" }
if ($Statuses) { $extra+="StatusCheck.run();" }
$exec=$exec.Substring(0,$cut)+"return p; } public static void run() throws Exception { $extra OrderBench.run(); } }"
[IO.File]::WriteAllText("$work\ExecutionCheck.java",$exec)
$sources=@("$work\ExecutionCheck.java", "$root/tools/bench/BenchBoot.java", "$PSScriptRoot/OrderBench.java")
if ($Drinks) { $sources+="$PSScriptRoot/DrinkCheck.java" }
if ($Statuses) { $sources+="$PSScriptRoot/StatusCheck.java" }
if ($LocalExecution) {
    $sources+="$root/src/main/java/sts1solver/drive/Driver.java"
    $sources+="$root/src/main/java/sts1solver/search/Action.java"
    $sources+="$root/src/main/java/sts1solver/Gameplay.java"
    if ($Drinks) { $sources+="$root/src/main/java/sts1solver/fast/NumericBelt.java" }
}
& javac -proc:none -source 8 -target 8 -encoding UTF-8 -cp $cp -d $work $sources
if($LASTEXITCODE) { throw 'compile failed' }
$argv=@('-Xms256m','-Xmx1536m','-Djava.awt.headless=true','-Dfile.encoding=UTF-8',"-Duser.home=$homeDir","-Djava.io.tmpdir=$tmpDir",
        "-Dorder.repeat=$Repeat","-Dorder.ms=$BudgetMs","-Dorder.cases=$Cases","-Dorder.execute=$($Execution.IsPresent)",'-cp',$cp,'BenchBoot','execution-check') | ForEach-Object { '"' + $_ + '"' }
$saved=@($env:USERPROFILE,$env:LOCALAPPDATA,$env:APPDATA,$env:TEMP,$env:TMP)
try {
    $env:USERPROFILE=$homeDir; $env:LOCALAPPDATA=$homeDir; $env:APPDATA=$homeDir; $env:TEMP=$tmpDir; $env:TMP=$tmpDir
    $child=Start-Process -FilePath "$game\jre\bin\java.exe" -WindowStyle Hidden -WorkingDirectory $work -PassThru -ArgumentList $argv -RedirectStandardOutput "$work\stdout.log" -RedirectStandardError "$work\stderr.log"
} finally {
    $env:USERPROFILE,$env:LOCALAPPDATA,$env:APPDATA,$env:TEMP,$env:TMP=$saved
}
$child.WaitForExit()
Get-Content -Encoding UTF8 "$work\stderr.log" -Tail 18
$logFile="$homeDir\sts1-battle-solver\solver.log"
if ($child.ExitCode -or !(Test-Path "$work\completed")) {
    Get-Content -Encoding UTF8 $logFile -Tail 16
    throw "failed $work"
}
Get-Content -Encoding UTF8 $logFile | Where-Object { $_ -match 'INFO (ORDER |HARNESS complete)' }
Get-Content -Encoding UTF8 "$work\order.tsv"
