#!/bin/sh
# Each bind-mounted data dir owned by the UID its service runs as. Runs on every `up`.
set -eu

chown -R 70:70 /pgdata                       # postgres
chown -R 999:999 /redisdata                  # redis
chown -R 10001:10001 /applogs                # app (Dockerfile `systemuser`)
chown -R 65534:65534 /promdata /amdata       # prometheus, alertmanager (nobody)
echo "init-data: ready"
