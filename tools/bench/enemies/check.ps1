# Run against a built solver in a disposable headless room.
# powershell -NoProfile -ExecutionPolicy Bypass -File tools/bench/enemies/check.ps1 -SolverJar path\to\solver.jar -Cards -Recovery
[CmdletBinding()]
param(
    [Parameter(Mandatory=$true)][string]$SolverJar,
    [switch]$Cards,
    [switch]$Recovery,
    [string]$SteamDir="${env:ProgramFiles(x86)}\Steam",
    [string]$GameDir="$SteamDir\steamapps\common\SlayTheSpire",
    [string]$WorkshopDir="$SteamDir\steamapps\workshop\content\646570",
    [ValidateRange(10,600)][int]$TimeoutSeconds=120
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot\..\..\..").Path
$java="$GameDir\jre\bin\java.exe"
$deps=@("$GameDir\desktop-1.0.jar","$WorkshopDir\1605060445\ModTheSpire.jar","$WorkshopDir\1605833019\BaseMod.jar")
foreach ($file in @($java,$SolverJar)+$deps) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing $file" }
}
$work=Join-Path "$root\build\numeric\phase" ([Guid]::NewGuid().ToString('N').Substring(0,10))
$private="$work\home"
$temp="$work\temp"
New-Item -ItemType Directory $private,$temp | Out-Null
Copy-Item -LiteralPath $SolverJar -Destination "$work\solver.jar"
$cp=(@($work,"$work\solver.jar")+$deps) -join ';'
$hash=(Get-FileHash -LiteralPath "$work\solver.jar" -Algorithm SHA256).Hash
Write-Output "Enemy checks $work solver=$hash"
[IO.File]::WriteAllText("$work\run.json",(@{
    solverSha256=$hash; mode='duel'; cards=[bool]$Cards; recovery=[bool]$Recovery
} | ConvertTo-Json))
# Use the same headless room setup as execution-check, without loading
# the rest of its test suite or touching the user's game profile.
$entry=Get-Content -LiteralPath "$root\tools\bench\ExecutionCheck.java" -Raw -Encoding UTF8
$begin=$entry.IndexOf('static AbstractPlayer room(Synthetic.Spec spec,int expectedHand)')
if ($begin -lt 0) { throw 'Missing room bootstrap' }
$end=$entry.IndexOf('return p;', $begin)
if ($end -lt 0) { throw 'Incomplete room bootstrap' }
$checks=@("$PSScriptRoot\DuelCheck.java")
$runs='DuelCheck.run();'
if ($Cards) {
    $checks+="$PSScriptRoot\SimpleCardCheck.java"
    $runs+=' SimpleCardCheck.run();'
}
if ($Recovery) {
    $checks+="$PSScriptRoot\RecoveryCheck.java"
    $runs+=' RecoveryCheck.run();'
}
$entry=$entry.Substring(0,$end)+'return p; } public static void run() throws Exception { '+$runs+' } }'
[IO.File]::WriteAllText("$work\ExecutionCheck.java",$entry)
& javac -proc:none -source 8 -target 8 -encoding UTF-8 -cp $cp -d $work "$work\ExecutionCheck.java" $checks "$PSScriptRoot\..\BenchBoot.java"
if ($LASTEXITCODE) { throw 'Enemy check compile failed' }
$argv=@('-Xms128m','-Xmx768m','-Djava.awt.headless=true','-Dfile.encoding=UTF-8',
    "-Duser.home=$private","-Djava.io.tmpdir=$temp",'-cp',$cp,'BenchBoot','execution-check') |
    ForEach-Object { '"' + $_ + '"' }
$envs=@{USERPROFILE=$private;LOCALAPPDATA=$private;APPDATA=$private;TEMP=$temp;TMP=$temp}
$saved=@{}
try {
    foreach ($key in $envs.Keys) {
        $saved[$key]=[Environment]::GetEnvironmentVariable($key,'Process')
        [Environment]::SetEnvironmentVariable($key,$envs[$key],'Process')
    }
    $child=Start-Process -FilePath $java -WindowStyle Hidden -WorkingDirectory $work -PassThru -ArgumentList $argv -RedirectStandardOutput "$work\stdout.log" -RedirectStandardError "$work\stderr.log"
} finally {
    foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key,$saved[$key],'Process') }
}
$null=$child.Handle
if (!$child.WaitForExit(1000*$TimeoutSeconds)) { $child.Kill(); throw "Timeout in $work" }
$child.WaitForExit()
$log="$private\sts1-battle-solver\solver.log"
if (Test-Path -LiteralPath $log) {
    Select-String -LiteralPath $log -Pattern 'INFO DUEL ' | ForEach-Object { Write-Output $_.Line }
}
if ($child.ExitCode -ne 0 -or !(Test-Path -LiteralPath $log) -or
    !(Select-String -LiteralPath $log -Pattern 'HARNESS complete' -Quiet) -or
    ($Cards -and !(Select-String -LiteralPath $log -Pattern 'INFO DUEL cards=' -Quiet)) -or
    ($Recovery -and !(Select-String -LiteralPath $log -Pattern 'INFO DUEL recovery=' -Quiet)) -or
    !(Select-String -LiteralPath $log -Pattern 'INFO DUEL complete' -Quiet)) {
    Get-Content -LiteralPath "$work\stderr.log" -Tail 18
    throw "Enemy check failed in $work"
}
