$ErrorActionPreference='Stop'
$dir=New-Item -ItemType Directory -Path (Join-Path $env:TEMP ("pilot-images-"+[guid]::NewGuid().ToString('N')))
$images=[ordered]@{backend='project-pilot-project-pilot-backend:latest';postgres='pgvector/pgvector:pg16';broker='rabbitmq:4-alpine';redis='redis:7-alpine'}
$rows=@()
foreach($item in $images.GetEnumerator()){
    $label=$item.Key
    $archive=Join-Path $dir.FullName "$label.tar"
    docker image save -o $archive $item.Value
    if($LASTEXITCODE){throw "Export failed for $label"}
    $argsList=@('run','--rm','--network','none','-v','pilot_advisory_cache:/root/.cache/trivy','-v',"$($dir.FullName):/in:ro",'aquasec/trivy:latest','image','--skip-db-update','--skip-java-db-update','--offline-scan','--no-progress','--scanners','vuln','--format','json','--input',"/in/$label.tar")
    docker @argsList > "scan-$label.log"
    if($LASTEXITCODE){throw "Scan failed for $label"}
    $report=Get-Content -Raw "scan-$label.log" | ConvertFrom-Json
    Write-Output "$label $($report.Metadata.ImageID) $($report.Results.Type)"
    foreach($r in $report.Results){
        foreach($v in $r.Vulnerabilities){
            $rows+=[pscustomobject]@{image=$label;type=$r.Type;package=$v.PkgName;version=$v.InstalledVersion;advisory=$v.VulnerabilityID;severity=$v.Severity;fix=$v.FixedVersion;status=$v.Status;reference=$v.PrimaryURL}
        }
    }
    $rows | Export-Csv -NoTypeInformation -Path advisory-inventory.csv
    if((Split-Path $archive -Parent) -eq $dir.FullName){Remove-Item -LiteralPath $archive}
}
