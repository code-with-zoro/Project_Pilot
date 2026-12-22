param([Parameter(Mandatory)][string]$Build)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$buildFile=(Resolve-Path (Join-Path $Build 'project-pilot-0.1.0.jar')).Path
$fixture=New-Item -ItemType Directory -Path (Join-Path $env:TEMP ('pilot-controls-'+[guid]::NewGuid().ToString('N')))
$h2=Join-Path $env:USERPROFILE '.m2/repository/com/h2database/h2/2.3.232/h2-2.3.232.jar'
Copy-Item -LiteralPath "$PSScriptRoot/GuardrailControls.java","$PSScriptRoot/FixtureLedger.java" -Destination $fixture.FullName
Push-Location $fixture.FullName
try{
    Copy-Item -LiteralPath $buildFile -Destination ./fixture.jar
    & "$env:JAVA_HOME/bin/jar.exe" xf fixture.jar BOOT-INF/lib
    $classpath=".;BOOT-INF/lib/*;$h2"
    & "$env:JAVA_HOME/bin/javac.exe" -proc:none -cp $classpath FixtureLedger.java GuardrailControls.java
    & "$env:JAVA_HOME/bin/java.exe" -XX:TieredStopAtLevel=1 -cp $classpath GuardrailControls
} finally {
    Pop-Location
    $resolved=(Resolve-Path -LiteralPath $fixture.FullName).Path
    if((Split-Path $resolved -Parent) -eq $env:TEMP.TrimEnd('\') -and (Split-Path $resolved -Leaf) -match '^pilot-controls-[a-f0-9]{32}$'){
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
