"""#91: a stand-in for a hanging Internet inside the isolated network. Every public host the check names resolves here
(docker --add-host); connections on 80/443 are accepted, logged with the requested host (HTTP Host header or TLS SNI)
and then held open without an answer, so any mandatory Internet access shows up as a hang and a log line.
    python3 -I tarpit.py <log>"""
import asyncio
import sys
import time

LOG = open(sys.argv[1], "a", buffering=1)


def requested(data):
    if data[:1] == b"\x16":  # TLS ClientHello: find the server_name extension
        try:
            i = 43
            i += 1 + data[i]
            i += 2 + int.from_bytes(data[i:i + 2], "big")
            i += 1 + data[i]
            end = i + 2 + int.from_bytes(data[i:i + 2], "big")
            i += 2
            while i < end:
                kind, size = int.from_bytes(data[i:i + 2], "big"), int.from_bytes(data[i + 2:i + 4], "big")
                if kind == 0:
                    return data[i + 9:i + 4 + size].decode(errors="replace")
                i += 4 + size
        except IndexError:
            pass
        return "tls"
    for line in data.split(b"\r\n"):
        if line.lower().startswith(b"host:"):
            return line[5:].strip().decode(errors="replace")
    return data[:40].decode(errors="replace")


async def hold(reader, writer):
    port = writer.get_extra_info("sockname")[1]
    try:
        data = await asyncio.wait_for(reader.read(2048), 10)
    except asyncio.TimeoutError:
        data = b""
    LOG.write(f"{time.time():.3f}\t{writer.get_extra_info('peername')[0]}\t{port}\t{requested(data)}\n")
    await asyncio.sleep(600)
    writer.close()


async def main():
    servers = [await asyncio.start_server(hold, "0.0.0.0", port) for port in (80, 443)]
    await asyncio.gather(*(server.serve_forever() for server in servers))


asyncio.run(main())
