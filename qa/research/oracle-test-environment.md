# Oracle Database Free test environment (#182)

Status: prepared, NOT run. No image pulled, no licence accepted, nothing started. Research on 2026-12-09 used only registry
manifest/tag reads (anonymous), `docker manifest inspect`, and public web pages. Docker server: linux/arm64.

## Image options

| | Official `container-registry.oracle.com/database/free` | Community `gvenzl/oracle-free` (Docker Hub) |
|---|---|---|
| Publisher | Oracle (Oracle Linux 9 base, Oracle Database Container Team) | Gerald Venzl, Apache-2.0 scripts around Oracle's Free RPM |
| Version | 23.26.4.0 ("Oracle AI Database 26ai Free"); `latest` and `23.26.4.0` share one index digest | 23.26.4 (`23.26.4-slim-faststart`); `latest*` tags move |
| arm64 | native (index has linux/arm64 + linux/amd64) | native since 23.5 |
| Size | Full 1.92 GB compressed (arm64 layers); Oracle asks 13 GB free disk, 2 GB RAM. `-lite` variant exists (no XML DB, MLE, Data Pump, RMAN...) | slim ~1.5 GB compressed (`latest-faststart` arm64 config sha256:6a441f22...); faststart = pre-expanded DB |
| Startup | "normally ready in 20 s or less" (prebuilt DB); readiness line `DATABASE IS READY TO USE!` | similar with `-faststart`; `healthcheck.sh` included |
| Password | `ORACLE_PWD` (random if omitted) or Podman secret | `ORACLE_PASSWORD` / `ORACLE_RANDOM_PASSWORD`, `APP_USER` + `APP_USER_PASSWORD` |
| Service | `FREEPDB1` (PDB), `FREE` (CDB) | same |
| Licence statement | Registry page: all software in the image is under the Oracle Free Use Terms and Conditions, "provided in the container image"; "Your use of the container is subject to" them | README and Testcontainers page say nothing about Oracle terms; the Oracle binaries inside are still Oracle Free Use Terms software |

Recommendation: the official Oracle image. Same binaries, publisher and terms are unambiguous (no third party relicensing
Oracle bits), versions are tagged with the DB release, native arm64, and anonymous registry access works. Use the full image
(Oracle recommends it for development); `latest-lite` (index sha256:0d714311690f0481b49819ff6f35f756441ca165ad3d757c90a8e351fbf567da)
only if memory is a problem. gvenzl is the fallback if the 13 GB / 2 GB footprint hurts (`gvenzl/oracle-free:23.26.4-slim-faststart`;
`latest-faststart` index sha256:fbcb151fb81c13e6182ccaaa86443da3a623c0998a70c45ca043a75817cd18ef, arm64 sha256:c31c891f023b7da408f33334a56a31721ddbef9eac30dce4efb9f24c1ceaaa6a).
Testcontainers' Oracle Free module just wraps gvenzl images with no extra acceptance step.

## Pinned digests (official image)

- Index (`latest` = `23.26.4.0`): `container-registry.oracle.com/database/free@sha256:f5a1791bf5628fd1a97e07584ff5ac5537da5021c23e70f5083f48c8fcd6476e`
- linux/arm64 manifest: `sha256:838cdeec3210b40ac71016faf4012e1a31fb1aa990bc9cf9958a6c48f94148c3` (config sha256:18471bf9..., 26 layers)
- linux/amd64 manifest: `sha256:0f2792015eec52d167244eddfba8ab2e333bbf76a824a5615d2095f84a2b1740`
- Image config note: label `version` still reads 23.26.0 while the installed RPM is 23.26.3 per `INSTALL_FILE_1`; trust the tag/digest, and run `select banner_full from v$version` after first start to record the real release.

## The agreement and acceptance

- Agreement: "Oracle Free Use Terms and Conditions", https://www.oracle.com/downloads/licenses/oracle-free-license.html (the Free Use Terms the
  owner already reviewed). Image-specific statement is on https://container-registry.oracle.com/ords/ocr/ba/database/free ("The container
  image you have selected and all of the software that it contains is licensed under the Oracle Free Use Terms and Conditions which is
  provided in the container image. Your use of the container is subject to the terms of Oracle Free Use Terms and Conditions license.").
- Grant (verbatim, abridged): Oracle grants "a nonexclusive, nontransferable, limited license to ... (a) internally use the unmodified Programs for the
  purposes of developing, testing, prototyping and demonstrating your applications, and running the Programs for your own internal business
  operations; and (b) redistribute unmodified Programs and Programs Documentation ... provided that You do not charge Your end users any
  additional fees". Conditions: include the licence with any distribution; keep Oracle's notices; export/sanctions compliance; no reverse
  engineering. Separately Licensed Technology inside the image may carry its own terms (notice files in the image).
- Acceptance mechanism found: none enforced by the registry for this repository. Oracle's page says "No Podman registry secret is needed to pull
  the Free image" and the registry token endpoint issues an anonymous pull token (I read tags and manifests with it, no sign-in).
  Oracle's own troubleshooting text adds "If the registry presents a terms prompt, complete it and retry". The "Sign In" link on the page is
  optional. There is no accept-licence environment variable (unlike Microsoft SQL Server `ACCEPT_EULA` or Db2 `LICENSE=accept`). Not verifiable
  without pulling layers: whether a prompt appears in practice. If one appears the owner must complete it themselves; do not log in on their behalf.
- Therefore acceptance is by use (browse-wrap): pulling and running the image is the act of accepting. That is why the harness
  refuses to run unless the owner exports `ORACLE_FREE_TERMS_ACCEPTED=1`; the agent never sets it.

## What the owner would approve

> I have read the Oracle Free Use Terms and Conditions (https://www.oracle.com/downloads/licenses/oracle-free-license.html). I accept them for
> pulling and running `container-registry.oracle.com/database/free@sha256:f5a1791b...6476e` (Oracle AI Database 26ai Free 23.26.4.0, linux/arm64)
> in a disposable local Docker container labelled dev.sqlghost.test=1, for internal development and testing of this plug-in only, with synthetic
> data only. Oracle binaries are not redistributed (no image push, no binary committed, no release artifact containing them), nothing is purchased,
> and the container is deleted after testing.

Procedure after approval (owner-side or by explicit go-ahead in chat): `export ORACLE_FREE_TERMS_ACCEPTED=1`, then `qa/isolated/isolated.sh oracle`
(about 2 GB download, 13 GB disk, 3 GB RAM cap), `qa/isolated/isolated.sh down all` when done (also removes the image-less container; remove the image
with `docker rmi` only if desired). Second approval, separate: the JDBC driver `com.oracle.database.jdbc:ojdbc11:23.26.4.0.0` (Maven Central,
sha1 95a35a3f4617ec69b738ae39b6975ed12af06c24 for the ojdbc17 jar; compute the ojdbc11 sum when fetching) is under Oracle's FUTC licence; a copy for the instance
is needed at `/in/driver.jar` (DBeaver downloads its own on first connection otherwise, impossible on the `--internal` network).

## Harness integration (prepared, unrun)

- `qa/isolated/isolated.sh oracle`: container `sqlghost-iso-oracle`, label `dev.sqlghost.test=1`, network `sqlghost-iso` (internal, no Internet),
  image pinned by index digest (override with `ORACLE_IMAGE`), `--memory 3g`, optional loopback port `ORACLE_PORT`. Refuses without `ORACLE_FREE_TERMS_ACCEPTED=1`.
- Password: 24 random alphanumerics generated per run into `build/isolated/oracle/pwd` and `env` (mode 600, dir 700, `build/` is git-ignored), passed with `--env-file`
  (not on the command line), never echoed; the fixture is fed to `sqlplus` over stdin and its log is deleted on success and redacted on failure.
  `docker inspect` on the local machine shows `ORACLE_PWD`; acceptable for a throwaway container on the internal network.
- `qa/acceptance/oracle-fixture.sql`: synthetic `SQLGHOST` (connection user), `SALES_DEMO` and `FINANCE_DEMO` owner schemas (same table name in two schemas,
  view, sequence, composite key, composite index, quoted mixed-case table, 60-character table name, DUAL via the dictionary).
- `qa/isolated/inside.sh`: `ISOLATED_DB_KIND=oracle` writes connection "Isolated-Oracle" (provider `oracle`, driver `oracle_thin`,
  `jdbc:oracle:thin:@//host:1521/FREEPDB1`) with the password from `/in/dbpass` (host `ISOLATED_DB_PASSWORD_FILE`) and the jar from `/in/driver.jar`
  (via `ISOLATED_DOCKER_ARGS`, as for MySQL/StarRocks). Usage example:
  `ISOLATED_DB_KIND=oracle ISOLATED_PG_HOST=sqlghost-iso-oracle ISOLATED_PG_PORT=1521 ISOLATED_PG_DB=FREEPDB1 ISOLATED_DB_PASSWORD_FILE=build/isolated/oracle/pwd ISOLATED_DOCKER_ARGS="-v $OJDBC:/in/driver.jar:ro" qa/isolated/isolated.sh up ora <zip>`.
- Verified only: `bash -n` on both scripts and that `isolated.sh oracle` refuses without the flag. NOT verified: container start, fixture SQL syntax,
  the DBeaver `oracle_thin` driver id / `password` key in `data-sources.json` / Maven coordinate mapping, offline driver load. Expect fixes on first run.

## Caveats

- Oracle Free limits (internal use is fine): 2 CPU threads, 2 GB RAM, 12 GB user data; timings are not performance evidence.
- Do not store the image in a shared registry or ship it inside any release artifact (redistribution clause requires the licence copy and prohibits charging).
