param([switch]$Contract,[switch]$Hold,[string]$Image="pilot11/backend:candidate")
$Candidate=$true
$ErrorActionPreference='Stop'
$project="pilot-audit-"+[guid]::NewGuid().ToString('N').Substring(0,12)
$runLog="$project.log"
$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
$listener.Start()
$env:PILOT_PORT=$listener.LocalEndpoint.Port
$listener.Stop()
$env:WEBHOOK_PATH="/intake/"+[guid]::NewGuid().ToString('N')
$env:DB_USER='pilot'
foreach($name in @('JWT_SECRET','DB_PASSWORD','BROKER_PASSWORD','PROVIDER_ENCRYPTION_KEY')) { $bytes=New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes); [Environment]::SetEnvironmentVariable($name,[Convert]::ToBase64String($bytes),'Process') }
$definition=(Get-Content -Raw compose.yaml).Replace('    build: .','    image: project-pilot-project-pilot-backend:latest')
if ($definition -notmatch 'image: project-pilot-project-pilot-backend:latest' -or $project -notmatch '^pilot-audit-[a-f0-9]{12}$') {throw 'Unexpected test configuration'}
$definition=$definition.Replace('      RABBITMQ_DEFAULT_USER: pilot',"      RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS: '+S 2:2'`n      RABBITMQ_DEFAULT_USER: pilot")

$definition=$definition.Replace('  retries: 10','  retries: 45').Replace('      BIND_ADDRESS: 0.0.0.0',"      JAVA_TOOL_OPTIONS: '-XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -Xmx384m'`n      BIND_ADDRESS: 0.0.0.0")
if($Image -notmatch "^[a-zA-Z0-9./:_-]+$"){throw "Invalid image name"}
    $definition=$definition.Replace('project-pilot-project-pilot-backend:latest',$Image).Replace('pgvector/pgvector:pg16','pilot10/postgres:candidate').Replace('rabbitmq:4-alpine','pilot10/broker:candidate').Replace('redis:7-alpine','pilot10/redis:candidate')
$env:AUDIT_STACK=$project
try {
 $definition | docker compose -p $project -f - up --no-build --pull never -d --wait --wait-timeout 540 *> $runLog
 if ($LASTEXITCODE -ne 0) {
    docker logs "$project-rabbitmq-1" 2>&1 | Select-String 'failed|error|exception' | Select-Object -Last 8
    docker logs "$project-project-pilot-backend-1" 2>&1 | Select-String 'failed|error|exception' | Select-Object -Last 8
    throw 'Disposable stack did not start'
 }
 if($Candidate){
    docker exec "$project-postgres-pgvector-1" psql -U pilot -d pilot -Atc 'select max(installed_rank) from flyway_schema_history where success'
    if($LASTEXITCODE){throw 'Migration verification failed'}
    docker inspect -f '{{.Image}}' "$project-project-pilot-backend-1"

 }
 Write-Output "PILOT_PORT=$env:PILOT_PORT STACK=$project"
 if($Contract){
    node tools/contract.mjs
    if($LASTEXITCODE){throw 'Contract test failed'}
 }
 if($Hold){
    $until=(Get-Date).AddMinutes(45)
    while((Get-Date) -lt $until -and !(Test-Path "target/$project.stop")){Start-Sleep -Seconds 3}
 } else {
    Read-Host 'Press Enter to remove the disposable stack'
 }
} finally {
 $definition | docker compose -p $project -f - down -v
 if($LASTEXITCODE){throw "Cleanup failed for $project"}
 Write-Output "Removed disposable stack $project"
}
