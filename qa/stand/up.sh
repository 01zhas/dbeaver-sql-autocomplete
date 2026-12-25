#!/usr/bin/env bash
# Starts a labelled StarRocks 3.3 container (port 9030) and seeds it: acc (1500 tables tbl_N), sales/dwh/ods (800 each, <db>_t<N>).
set -euo pipefail
docker run -d --name sr --label dev.sqlghost.test=1 -p 9030:9030 starrocks/allin1-ubuntu:3.3-latest >/dev/null 2>&1 || docker start sr >/dev/null
# The BE needs fewer file descriptors than a sandbox allows (min_file_descriptor_number).
docker exec sr bash -c 'grep -q min_file_descriptor_number /data/deploy/starrocks/be/conf/be.conf || { echo "min_file_descriptor_number = 1000" >> /data/deploy/starrocks/be/conf/be.conf; supervisorctl restart beservice; }'
for i in $(seq 60); do docker exec sr mysql -h127.0.0.1 -P9030 -uroot -e 'select 1' >/dev/null 2>&1 && break; sleep 3; done
have=$(docker exec sr mysql -h127.0.0.1 -P9030 -uroot -N -e 'select count(*) from information_schema.tables where table_schema="acc"' 2>/dev/null || echo 0)
if [[ "$have" -lt 1500 ]]; then
  python3 - <<'PY' | docker exec -i sr mysql -h127.0.0.1 -P9030 -uroot
for db, prefix, n in (("acc", "tbl_", 1500), ("sales", "sales_t", 800), ("dwh", "dwh_t", 800), ("ods", "ods_t", 800), ("other", "o_", 5)):
    print(f"create database if not exists {db};")
    for i in range(1, n + 1):
        print(f"create table if not exists {db}.{prefix}{i} (id int, c1 varchar(20), c2 int, c3 date) distributed by hash(id) buckets 1 properties('replication_num'='1');")
PY
fi
echo "stand database ready"
