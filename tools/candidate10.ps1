$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$artifact=Get-Item target/project-pilot-0.1.0.jar
$hash=(Get-FileHash $artifact).Hash
$commit=git rev-parse HEAD
$context=New-Item -ItemType Directory (Join-Path $env:TEMP ("pilot-build-"+[guid]::NewGuid().ToString('N')))
Copy-Item -LiteralPath $artifact.FullName -Destination (Join-Path $context.FullName 'app.jar')
@"
FROM pilot10/runtime:candidate
LABEL org.opencontainers.image.revision="$commit" pilot.jar.sha256="$hash"
COPY app.jar /app.jar
USER 10001
ENTRYPOINT ["java","-jar","/app.jar"]
"@ | docker build --network none -t pilot10/backend:candidate -f - $context.FullName
if((Get-FileHash (Join-Path $context.FullName 'app.jar')).Hash -eq $hash){
    Remove-Item -LiteralPath (Join-Path $context.FullName 'app.jar')
}
Write-Output "source=$commit jar=$hash"
foreach($image in 'backend','postgres','broker','redis'){
    docker image inspect "pilot10/${image}:candidate" --format '{{.Id}}'
}
