param([string[]]$Labels=@('postgres','broker','redis','backend','extension'),[string]$Extension='target/extension10')
$ErrorActionPreference='Stop'
$dir=New-Item -ItemType Directory -Path (Join-Path $env:TEMP ("pilot10-"+[guid]::NewGuid().ToString('N')))
foreach($label in $Labels){
    if($label -notin 'postgres','broker','redis','backend','extension'){throw 'Unexpected target'}
    $archive=Join-Path $dir.FullName "$label.tar"
    if($label -eq 'extension'){
        Copy-Item -LiteralPath (Join-Path $Extension 'package-lock.json') -Destination $dir.FullName
        $mode='fs'
        $targetArgs=@('--include-dev-deps','/tmp/in')
    }else{
        docker image save -o $archive "pilot10/${label}:candidate"
        if($LASTEXITCODE){throw "Export failed for $label"}
        $mode='image'
        $targetArgs=@('--input',"/tmp/in/$label.tar")
    }
    docker run --rm --network none --entrypoint sh -v pilot_advisory_cache:/root/.cache/trivy -v "$($dir.FullName):/in:ro" aquasec/trivy:latest -ec 'cp -r /in /tmp/in && exec trivy "$@"' sh $mode --timeout 20m --parallel 4 --skip-db-update --skip-java-db-update --offline-scan --no-progress --scanners vuln --list-all-pkgs --format json @targetArgs > "target/phase10-$label.log"
    if($LASTEXITCODE){throw "Scan failed for $label"}
    if((Test-Path $archive) -and (Split-Path $archive -Parent) -eq $dir.FullName){Remove-Item -LiteralPath $archive}
    Write-Output "$label scanned"
}
