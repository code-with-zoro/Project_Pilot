param([string]$ExistingBackup)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$name='pilot10-'+[guid]::NewGuid().ToString('N').Substring(0,12)
$backup="$name-backup"
$source=docker compose ps -aq postgres-pgvector
if(!$source -or (docker inspect -f '{{.State.Status}}' $source) -ne 'exited'){throw 'Requires stopped original database'}
$volume=(docker inspect $source | ConvertFrom-Json).Mounts | Where-Object Destination -eq /var/lib/postgresql/data
if($volume.Name -ne 'project-pilot_postgres'){throw 'Unexpected storage'}
$settings=(docker compose config --format json | ConvertFrom-Json).services.'project-pilot-backend'.environment
$dir=New-Item -ItemType Directory "target/$name"
Copy-Item tools/UpgradeCheck.java $dir.FullName
Push-Location $dir.FullName
try{
    jar xf ../project-pilot-0.1.0.jar BOOT-INF
    & "$env:JAVA_HOME/bin/javac.exe" --release 21 -proc:none -cp 'BOOT-INF/classes;BOOT-INF/lib/*' UpgradeCheck.java
}finally{Pop-Location}
if($ExistingBackup){
    if($ExistingBackup -notmatch '^pilot10-[a-f0-9]{12}-backup$' -or (docker volume inspect -f '{{index .Labels "pilot10.backup"}}' $ExistingBackup) -ne 'true'){throw 'Unexpected backup'}
    $backup=$ExistingBackup
}else{
docker volume create --label pilot10.backup=true --label "expires=$([datetime]::UtcNow.AddDays(7).ToString('yyyy-MM-dd'))" $backup
docker run --rm --network none --mount "type=volume,source=$($volume.Name),target=/original,readonly" -v "${backup}:/backup" --entrypoint sh pilot10/postgres:candidate -ec 'test -f /original/PG_VERSION && cp -a /original/. /backup/'
}
try{
    docker run -d --rm --network none --name $name -v "${backup}:/backup:ro" --entrypoint sh pilot10/postgres:candidate -ec 'cp -a /backup/. "$PGDATA/" && exec docker-entrypoint.sh postgres' | Out-Null
    for($i=0;$i -lt 60;$i++){
        Start-Sleep 1
        if((docker exec $name sh -c 'pg_isready -h 127.0.0.1 >/dev/null && echo ready || true') -eq 'ready'){break}
    }
    docker exec $name sh -ec 'pg_dump -U "$1" -Fc -f /tmp/pilot.dump pilot && createdb -U "$1" rehearsal && pg_restore -U "$1" -d rehearsal --exit-on-error /tmp/pilot.dump' sh $settings.DB_USER
    @($settings.DB_USER,$settings.DB_PASSWORD,$settings.PROVIDER_ENCRYPTION_KEY) | docker run -i --rm --network "container:$name" -v "$($dir.FullName):/work:ro" -w /work --entrypoint java pilot10/runtime:candidate -cp '.:BOOT-INF/classes:BOOT-INF/lib/*' UpgradeCheck
}finally{
    if($name -match '^pilot10-[a-f0-9]{12}$'){docker stop $name | Out-Null}
}
