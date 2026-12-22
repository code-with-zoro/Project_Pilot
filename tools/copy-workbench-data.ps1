# One-time cold copy. Run from the repository root before the first single-container start.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$project = 'project-pilot-workbench'
$running = docker ps -q --filter "label=com.docker.compose.project=$project"
if ($running) { throw 'Stop the workbench before copying its data.' }
if (docker volume ls -q --filter 'name=^project-pilot-single_') { throw 'Single-container volumes already exist.' }
$broker = docker inspect "$project-rabbitmq-1" --format '{{range .Mounts}}{{if eq .Destination "/var/lib/rabbitmq"}}{{.Name}}{{end}}{{end}}'
if ($broker -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected RabbitMQ data mount.' }
$sources = @("${project}_postgres", "${project}_redis", "${project}_rabbit-data", $broker)
foreach ($volume in $sources) {
    docker volume inspect $volume --format '{{.Name}}' | Out-Null
    if (docker ps -q --filter "volume=$volume") { throw 'Source volume in use.' }
}
docker compose -f compose.all-in-one.yaml create --no-build --pull never
docker run --rm --network none --entrypoint bash `
    -v "${project}_postgres:/old/db:ro" -v "${project}_redis:/old/cache:ro" `
    -v "${project}_rabbit-data:/old/mnesia:ro" -v "${broker}:/old/broker:ro" `
    -v project-pilot-single_postgres:/var/lib/postgresql/data `
    -v project-pilot-single_redis:/data -v project-pilot-single_rabbit:/var/lib/rabbitmq `
    project-pilot:all-in-one -ec '
      test "$(cat /old/db/PG_VERSION)" = 16
      test ! -e /old/db/postmaster.pid
      test ! -e "$PGDATA/PG_VERSION"
      cp -a /old/db/. "$PGDATA/"
      cp -a /old/cache/. /data/
      cp -a /old/broker/. /var/lib/rabbitmq/
      mkdir -p /var/lib/rabbitmq/mnesia
      cp -a /old/mnesia/. /var/lib/rabbitmq/mnesia/
      chown -R rabbitmq:rabbitmq /var/lib/rabbitmq
      chown -R redis:redis /data
      diff -qr /old/db "$PGDATA"
      diff -qr /old/mnesia /var/lib/rabbitmq/mnesia
      diff -qr /old/cache /data
    '
