"""Slow enterprise database simulator, server side (#27, #85, #87): a protocol-aware TCP proxy in front of PostgreSQL
and StarRocks (MySQL protocol) that delays metadata requests only and records every request.

Network round-trip time, jitter and outages are Toxiproxy's job (qa/slowdb/slowdb.sh puts Toxiproxy in front of
this proxy). This proxy adds the "metadata response delay" of a loaded server: a request whose SQL reads the catalog
(pg_catalog, information_schema, SHOW ...) is held for the configured delay before it reaches the server, so the
client sees the server answer that much later, while ordinary queries pass at once. It can also drop the connection
on a metadata request with a configured probability (intermittent failure).

Every request is logged as one JSON line: listener label (one per benchmark arm), metadata or not, the delay applied,
request and response bytes, time to the first and the last response byte. These are the request counts and the
transferred bytes of the benchmark report.

    python3 -I metaproxy.py <config.json> <log.jsonl> <label>=<pg|mysql>:<listen-port>:<host>:<port> ...

config.json is re-read when it changes: {"meta_delay_ms": 500, "meta_jitter_ms": 50, "fail_rate": 0.0}.
Only for disposable synthetic databases; it never sees TLS (the harness connects without SSL).
"""
import asyncio
import hashlib
import json
import os
import random
import re
import sys
import time

CONFIG, LOG = sys.argv[1], open(sys.argv[2], "a", buffering=1)
METADATA = re.compile(rb"(?i)\b(pg_catalog|information_schema|pg_namespace|pg_class|pg_attribute|pg_proc|pg_type|"
                      rb"pg_constraint|pg_index|pg_description|pg_settings|pg_roles|pg_database|pg_tables|pg_views|"
                      rb"pg_inherits|pg_get_|has_table_privilege)\b|^\s*(show|describe|desc)\s")
_config = {"mtime": None, "value": {}}


def config():
    try:
        mtime = os.stat(CONFIG).st_mtime_ns
        if mtime != _config["mtime"]:
            with open(CONFIG) as handle:
                _config["value"] = json.load(handle)
            _config["mtime"] = mtime
    except (OSError, ValueError):
        pass
    return _config["value"]


class Request:
    def __init__(self, label, client, meta, sql, size, delay):
        self.label, self.client, self.meta, self.sql, self.size, self.delay = label, client, meta, sql, size, delay
        self.start = time.monotonic()
        self.wall = time.time()
        self.first = self.last = None
        self.response = 0

    def close(self, outcome="ok"):
        LOG.write(json.dumps({
            "ts": round(self.wall, 3), "label": self.label, "client": self.client, "metadata": self.meta,
            "sql": self.sql[:120], "digest": hashlib.sha1(self.sql.encode("utf-8", "replace")).hexdigest(), "delay_ms": self.delay, "request_bytes": self.size, "response_bytes": self.response,
            "first_byte_ms": None if self.first is None else round((self.first - self.start) * 1000, 1),
            "last_byte_ms": None if self.last is None else round((self.last - self.start) * 1000, 1),
            "outcome": outcome}) + "\n")


def pg_messages(buffer, state):
    """Splits complete PostgreSQL frontend messages; returns (sql texts, consumed bytes)."""
    sqls, offset, kinds = [], 0, set()
    while True:
        if state["untyped"]:
            if len(buffer) - offset < 4:
                break
            size = int.from_bytes(buffer[offset:offset + 4], "big")
            if len(buffer) - offset < size:
                break
            code = int.from_bytes(buffer[offset + 4:offset + 8], "big")
            if code not in (80877103, 80877104):  # SSLRequest / GSSENCRequest: the startup message follows untyped
                state["untyped"] = False
            offset += size
            continue
        if len(buffer) - offset < 5:
            break
        kind = buffer[offset:offset + 1]
        size = int.from_bytes(buffer[offset + 1:offset + 5], "big")
        if len(buffer) - offset < 1 + size:
            break
        body = buffer[offset + 5:offset + 1 + size]
        if kind == b"Q":
            sqls.append(body.rstrip(b"\0"))
        elif kind == b"P":
            name, sql = body.split(b"\0", 2)[:2] if body.count(b"\0") >= 2 else (b"", b"")
            if name:
                state["named"][name] = sql  # a server-prepared statement: later Binds carry only its name
            sqls.append(sql)
        elif kind == b"B":
            parts = body.split(b"\0", 2)
            if len(parts) > 2 and parts[1] in state["named"] and b"P" not in kinds:
                sqls.append(state["named"][parts[1]])
        kinds.add(kind)
        offset += 1 + size
    return sqls, offset


def mysql_messages(buffer, state):
    """Splits complete MySQL client packets; COM_QUERY (3) and COM_STMT_PREPARE (22) carry SQL."""
    sqls, offset = [], 0
    while len(buffer) - offset >= 4:
        size = int.from_bytes(buffer[offset:offset + 3], "little")
        if len(buffer) - offset < 4 + size:
            break
        body = buffer[offset + 4:offset + 4 + size]
        if state["handshake"]:
            state["handshake"] = False  # the client's handshake response
        elif body[:1] in (b"\x03", b"\x16"):
            sqls.append(body[1:])
        offset += 4 + size
    return sqls, offset


async def handle(label, protocol, host, port, reader, writer):
    client = writer.get_extra_info("peername")[0]
    try:
        upstream_reader, upstream_writer = await asyncio.open_connection(host, port)
    except OSError:
        writer.close()
        return
    state = {"untyped": True, "handshake": True, "current": None, "named": {}}
    split = pg_messages if protocol == "pg" else mysql_messages

    def finish(outcome="ok"):
        if state["current"] is not None:
            state["current"].close(outcome)
            state["current"] = None

    async def client_to_server():
        pending = b""
        try:
            while data := await reader.read(65536):
                pending += data
                sqls, consumed = split(pending, state)
                chunk, pending = pending[:consumed], pending[consumed:]
                if not chunk:
                    continue
                if sqls:
                    meta = any(METADATA.search(sql) for sql in sqls)
                    settings = config()
                    delay = 0
                    if meta:
                        delay = max(0, settings.get("meta_delay_ms", 0) + random.uniform(-1, 1) * settings.get("meta_jitter_ms", 0))
                    finish()
                    request = Request(label, client, meta, b"; ".join(sqls).decode(errors="replace"), len(chunk), round(delay))
                    state["current"] = request
                    if meta and random.random() < settings.get("fail_rate", 0):
                        finish("dropped")
                        break
                    if delay:
                        await asyncio.sleep(delay / 1000)
                upstream_writer.write(chunk)
                await upstream_writer.drain()
        except (ConnectionError, OSError):
            pass
        finally:
            for w in (upstream_writer, writer):
                w.close()

    async def server_to_client():
        try:
            while data := await upstream_reader.read(65536):
                current = state["current"]
                if current is not None:
                    now = time.monotonic()
                    current.first = current.first or now
                    current.last = now
                    current.response += len(data)
                writer.write(data)
                await writer.drain()
        except (ConnectionError, OSError):
            pass
        finally:
            finish()
            for w in (upstream_writer, writer):
                w.close()

    await asyncio.gather(client_to_server(), server_to_client())


async def main():
    servers = []
    for spec in sys.argv[3:]:
        label, rest = spec.split("=", 1)
        protocol, listen, host, port = rest.split(":")
        servers.append(await asyncio.start_server(
            lambda r, w, label=label, protocol=protocol, host=host, port=int(port): handle(label, protocol, host, port, r, w),
            "0.0.0.0", int(listen)))
    await asyncio.gather(*(server.serve_forever() for server in servers))


asyncio.run(main())
