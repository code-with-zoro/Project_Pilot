#!/bin/bash
set -eu
: "${PILOT_PORT:?}" "${DB_USER:?}" "${DB_PASSWORD:?}" "${JWT_SECRET:?}" "${BROKER_PASSWORD:?}" "${PROVIDER_ENCRYPTION_KEY:?}" "${WEBHOOK_PATH:?}"
children=()
shutdown(){
  trap - EXIT TERM INT
  if [[ -n ${app:-} ]]; then kill -TERM "$app" 2>/dev/null || true; wait "$app" || true; fi
  for pid in "${children[@]}"; do kill -TERM "$pid" 2>/dev/null || true; done
  wait || true
}
trap shutdown EXIT
trap 'exit 0' TERM INT
install -d -m 0700 -o rabbitmq -g rabbitmq /var/lib/rabbitmq
install -d -m 0700 -o redis -g redis /data
export BIND_ADDRESS=0.0.0.0 PILOT_CONTAINER=true DB_URL=jdbc:postgresql://127.0.0.1:5432/pilot
export SPRING_DATA_REDIS_HOST=127.0.0.1 SPRING_RABBITMQ_HOST=127.0.0.1 SPRING_RABBITMQ_USERNAME=pilot SPRING_RABBITMQ_PASSWORD="$BROKER_PASSWORD"
env -i PATH="$PATH" LANG="$LANG" PGDATA="$PGDATA" POSTGRES_USER="$DB_USER" POSTGRES_PASSWORD="$DB_PASSWORD" POSTGRES_DB=pilot \
  docker-entrypoint.sh postgres -c listen_addresses=127.0.0.1 &
children+=($!)
env -i PATH="$PATH" HOME=/data setpriv --reuid=redis --regid=redis --init-groups \
  redis-server --dir /data --bind 127.0.0.1 &
children+=($!)
env -i PATH="$PATH" LANG=C.UTF-8 HOME=/var/lib/rabbitmq RABBITMQ_HOME="$RABBITMQ_HOME" RABBITMQ_NODENAME=rabbit@rabbitmq \
  RABBITMQ_DEFAULT_USER=pilot RABBITMQ_DEFAULT_PASS="$BROKER_PASSWORD" ERL_EPMD_ADDRESS=127.0.0.1 \
  RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS="+S 2:2" setpriv --reuid=rabbitmq --regid=rabbitmq --init-groups rabbitmq-server &
children+=($!)
for attempt in {1..180}; do
  for pid in "${children[@]}"; do kill -0 "$pid" || exit 1; done
  if pg_isready -q -h 127.0.0.1 -U "$DB_USER" -d pilot && [[ $(redis-cli ping) == PONG ]] && (exec 4<>/dev/tcp/127.0.0.1/5672) 2>/dev/null; then break; fi
  if [[ $attempt == 180 ]]; then exit 1; fi
  sleep 1
done
cd /tmp
HOME=/tmp setpriv --reuid=pilotapp --regid=pilotapp --init-groups java -jar /app.jar &
app=$!
wait -n "$app" "${children[@]}" || true
echo 'A required service exited' >&2
exit 1
