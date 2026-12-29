# Run from the repository with Windows PowerShell and a Java 8 JDK.
# Example: powershell -NoProfile -File tools/bench/watcher/check.ps1
[CmdletBinding()]
param(
    [string]$SolverJar,
    [string]$SteamDir="${env:ProgramFiles(x86)}\Steam",
    [string]$GameDir="$SteamDir\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir="$SteamDir\steamapps\workshop\content\646570",
    [ValidateRange(16,23)][int]$CacheBits=22,
    [ValidateRange(10,600)][int]$Seconds=180
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot\..\..\..").Path
if (!$SolverJar) { $SolverJar="$root\dist\SpireSolver.jar" }
$java="$GameDir\jre\bin\java.exe"
$deps=@("$GameDir\desktop-1.0.jar","$WorkshopDir\1605060445\ModTheSpire.jar","$WorkshopDir\1605833019\BaseMod.jar")
foreach ($file in @($java,$SolverJar)+$deps) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing $file" }
}
$work=Join-Path "$root\build\kernel\watcher" ([Guid]::NewGuid().ToString('N').Substring(0,10))
$private="$work\home"
$temp="$work\temp"
New-Item -ItemType Directory $private,$temp | Out-Null
Copy-Item -LiteralPath $SolverJar -Destination "$work\solver.jar"
$cp=(@($work,"$work\solver.jar")+$deps) -join ';'
$hash=(Get-FileHash -LiteralPath "$work\solver.jar" -Algorithm SHA256).Hash
Write-Output "Watcher oracle $work solver=$hash cacheBits=$CacheBits"
# Use the existing isolated launcher without editing its production switches.
[IO.File]::WriteAllText("$work\ExecutionCheck.java",@'
package sts1solver.search;
public class ExecutionCheck {
    public static void run() throws Exception { WatcherCheck.run(); }
}
'@)
& javac -J-XX:+UseSerialGC -J-XX:TieredStopAtLevel=1 -proc:none -source 8 -target 8 -encoding UTF-8 -cp $cp -d $work "$work\ExecutionCheck.java" "$PSScriptRoot\WatcherCheck.java" "$PSScriptRoot\..\BenchBoot.java"
if ($LASTEXITCODE) { throw 'Watcher oracle compile failed' }
$argv=@('-Xms128m','-Xmx600m','-XX:+UseSerialGC','-Djava.awt.headless=true','-Dfile.encoding=UTF-8',
    "-Duser.home=$private","-Djava.io.tmpdir=$temp","-Dwatcher.cacheBits=$CacheBits",
    '-Dsts1bench.midfight=true','-Dsts1bench.varyDecks=true','-cp',$cp,'BenchBoot','execution-check') |
    ForEach-Object { '"' + $_ + '"' }
$environment=@{USERPROFILE=$private;LOCALAPPDATA=$private;APPDATA=$private;TEMP=$temp;TMP=$temp}
$saved=@{}
try {
    foreach ($key in $environment.Keys) {
        $saved[$key]=[Environment]::GetEnvironmentVariable($key,'Process')
        [Environment]::SetEnvironmentVariable($key,$environment[$key],'Process')
    }
    $child=Start-Process -FilePath $java -WindowStyle Hidden -WorkingDirectory $work -PassThru -ArgumentList $argv -RedirectStandardOutput "$work\stdout.log" -RedirectStandardError "$work\stderr.log"
} finally {
    foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key,$saved[$key],'Process') }
}
$null=$child.Handle
if (!$child.WaitForExit(1000*$Seconds)) { $child.Kill(); throw "Timeout in $work" }
$child.WaitForExit()
$log="$private\sts1-battle-solver\solver.log"
if (Test-Path -LiteralPath $log) {
    Select-String -LiteralPath $log -Pattern 'INFO WATCHER ' | ForEach-Object { Write-Output $_.Line }
}
if ($child.ExitCode -ne 0 -or !(Test-Path -LiteralPath $log) -or
    !(Select-String -LiteralPath $log -Pattern 'HARNESS complete' -Quiet) -or
    @(Select-String -LiteralPath $log -Pattern 'INFO WATCHER native ').Count -ne 2) {
    Get-Content -LiteralPath "$work\stderr.log" -Tail 16
    throw "Watcher check failed in $work"
}
