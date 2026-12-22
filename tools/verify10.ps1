param([Parameter(Mandatory)][string]$Extension,[Parameter(Mandatory)][string]$Build)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$jar=(Get-FileHash (Join-Path $Build 'project-pilot-0.1.0.jar')).Hash
$images=@()
foreach($name in 'backend','postgres','broker','redis'){
    $tag="pilot10/${name}:candidate"
    $scan=Get-Content -Raw "target/phase10-$name.log" | ConvertFrom-Json
    $actual=(docker image inspect $tag | ConvertFrom-Json)[0]
    if(!$actual.RootFS.Layers -or ($actual.RootFS.Layers -join ',') -ne ($scan.Metadata.ImageConfig.rootfs.diff_ids -join ',')){
        throw "Image layers differ for $name"
    }
    if($name -eq 'backend'){
        $revision=$actual.Config.Labels.'org.opencontainers.image.revision'
        if(!$revision -or $actual.Config.Labels.'pilot.jar.sha256' -ne $jar){throw 'Backend identity mismatch'}
        $hash=docker run --rm --network none --entrypoint sha256sum $tag /app.jar
        if($hash.Split(' ')[0] -ne $jar){throw 'Packaged jar hash differs from build'}
    }
    $images+=[ordered]@{tag=$tag;dockerId=$actual.Id;scanId=$scan.Metadata.ImageID;verifiedLayers=$actual.RootFS.Layers.Count}
}
$buildCommit=git -C $Extension rev-parse HEAD
if(git -C $Extension status --porcelain){throw 'Extension changed since checkpoint'}
python tools/report10.py $Extension $Build
$identity=Get-Content -Raw phase10-artifacts.json | ConvertFrom-Json -AsHashtable
$identity.backendCommit=$revision
$identity.extensionCommit=$buildCommit
$identity.images=$images
$identity | ConvertTo-Json -Depth 6 | Set-Content -Encoding utf8 phase10-artifacts.json
Write-Output "Verified candidate image layers, JAR and VSIX for $revision and $buildCommit"
