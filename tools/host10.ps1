param([Parameter(Mandatory)][string]$Extension)
$ErrorActionPreference='Stop'
$dir=New-Item -ItemType Directory -Path (Join-Path $env:TEMP ('pilot-host-'+[guid]::NewGuid().ToString('N')))
foreach($name in 'api','ui','lib','profile','profile/User','extensions'){
    New-Item -ItemType Directory -Path (Join-Path $dir.FullName $name) | Out-Null
}
Set-Content "$dir/api/Main.java" 'class Main { int total(){return 42;} }'
Set-Content "$dir/api/pom.xml" '<project><name>spring-boot-starter</name></project>'
Set-Content "$dir/ui/app.ts" 'export function total(){return 42}'
Set-Content "$dir/ui/package.json" '{"dependencies":{"react":"*","express":"*","mongoose":"*"}}'
Set-Content "$dir/lib/main.py" 'def total(): return 42'
foreach($name in 'api','ui','lib'){Set-Content "$dir/$name/.evn" 'SYNTHETIC=local'}
Set-Content "$dir/profile/User/settings.json" '{"telemetry.telemetryLevel":"off","update.mode":"none","extensions.autoCheckUpdates":false,"extensions.autoUpdate":false,"workbench.startupEditor":"none"}'
Set-Content "$dir/fixture.code-workspace" '{"folders":[{"path":"api"},{"path":"ui"},{"path":"lib"}]}'
$code=Join-Path $env:LOCALAPPDATA 'Programs/Microsoft VS Code/Code.exe'
$tests=(Resolve-Path tools/host10.cjs).Path
$process=Start-Process -WindowStyle Hidden -FilePath $code -ArgumentList @('--new-window','--disable-extensions','--skip-welcome','--skip-release-notes','--disable-updates','--disable-workspace-trust',"--user-data-dir=`"$dir/profile`"","--extensions-dir=`"$dir/extensions`"","--extensionDevelopmentPath=`"$Extension`"","--extensionTestsPath=`"$tests`"","`"$dir/fixture.code-workspace`"") -PassThru
if(!$process.WaitForExit(120000)){throw 'Extension Host test timeout'}
if($process.ExitCode -ne 0){throw 'Extension Host failed'}
Get-Content target/host10-result.log
