#!/bin/bash
set -eu
pg_isready -q -U "$DB_USER" -d pilot
[[ $(redis-cli ping) == PONG ]]
exec 4<>/dev/tcp/127.0.0.1/5672
exec 3<>/dev/tcp/127.0.0.1/"$PILOT_PORT"
printf 'GET /actuator/health HTTP/1.0\r\nHost: localhost\r\nConnection: close\r\n\r\n' >&3
grep -q '"status":"UP"' <&3
