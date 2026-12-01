# Debian package (Windows Maven build)

From the repository root in Windows Command Prompt:

```cmd
mvn -Pdeb clean verify
```

Requires JDK 21+, Maven, and Maven repository access on the first build. There is no PowerShell, Docker, WSL, Python, dpkg, or native compiler build requirement. Maven uses jdeb 1.14 to build the package; Ant stages LF-terminated text and Java verifies the resulting archive. Normal Maven builds do not create a Debian package.

The output is `target/aprs-welcome-center-<Maven version>.deb`, for example `aprs-welcome-center-1.0.26.deb`. No Debian revision or architecture suffix is added. The internal version comes from Maven, and the internal architecture is `all`. The package contains the executable Spring Boot JAR, including all bundled jSerialComm native libraries, not the thin `.jar.original`.

## Target requirements

A Debian-family Linux system using systemd with a packaged Java 21 runtime available from its configured repositories. `openjdk-21-jre-headless` is preferred, with `java21-runtime-headless` providers allowed. Debian 13 is a suitable initial validation target. A manually installed JRE alone does not satisfy APT dependencies. If `/usr/bin/java` selects an older JRE, set `JAVA_BIN` in the configuration file to the Java 21+ executable.

The same payload contains native serial libraries for x86, x86-64, ARM variants, ARM64, and ppc64le. Java availability alone does not establish serial support on other architectures. amd64 and arm64 are the initial intended validation targets; neither is claimed hardware-tested by the Windows build. No native compilation occurs during packaging or installation.

## Install and configure

```sh
sudo apt install ./aprs-welcome-center-1.0.26.deb
```

Fresh installations use debconf to request the HTTP port (default 8080), database directory (`/var/lib/aprs-welcome-center/db`), temporary directory (`/var/cache/aprs-welcome-center`), and whether to enable/start the service (default yes). Noninteractive installs use these defaults or preseeded answers:

```sh
printf '%s\n' \
  'aprs-welcome-center aprs-welcome-center/port string 8081' \
  'aprs-welcome-center aprs-welcome-center/enable boolean false' \
  | sudo debconf-set-selections
sudo env DEBIAN_FRONTEND=noninteractive apt install ./aprs-welcome-center-1.0.26.deb
```

Configuration is generated once at `/etc/default/aprs-welcome-center`, owned by root. It is **not a dpkg conffile**: maintainer scripts create it if missing, preserve existing edits during upgrades, and remove it only on purge. Edit it directly after installation; `dpkg-reconfigure` does not overwrite an existing file. Stop the service before changing directories, move the database yourself, arrange ownership, and restart. The package never migrates databases or recursively changes ownership.

Choose dedicated absolute data/temp directories below `/var/lib`, `/var/cache`, `/srv`, `/mnt`, `/media`, `/home/<user>`, or `/opt/<application>`. Paths may contain letters, digits, spaces, underscores, dots and hyphens. Symlinks, traversal, and trailing slashes are rejected. Existing selected directories must belong to `aprswc`; parents must allow that account to traverse them. Database and temporary directories must be separate.

The `aprswc` system account owns the writable directories and belongs to `dialout` for typical Debian serial device permissions. Custom device rules may require local configuration. The temporary filesystem must permit native library loading (not `noexec`). The launcher sets `java.io.tmpdir` and a jSerialComm application ID, and verifies Java 21+. No library is downloaded at runtime.

Files:

- `/usr/share/aprs-welcome-center/aprs-welcome-center.jar`: root-owned application.
- `/usr/bin/aprs-welcome-center`: launcher; run as `aprswc`, not root.
- `/usr/lib/systemd/system/aprs-welcome-center.service`: packaged systemd unit.
- `/var/lib/aprs-welcome-center`: working directory; application processor logs live in its `logs` subdirectory.
- `/usr/share/doc/aprs-welcome-center`: license and these instructions.

The unit is always installed. Declining automatic startup leaves it disabled. Start it later with:

```sh
sudo systemctl enable --now aprs-welcome-center
sudo systemctl status aprs-welcome-center
sudo journalctl -u aprs-welcome-center
```

For foreground use with the service stopped: `sudo -u aprswc /usr/bin/aprs-welcome-center`.

## Upgrade, remove, purge

Install a newer `.deb` with the same `apt install ./...` command. Configuration and data are preserved. An active service is stopped before replacing the JAR and started afterward; stopped/disabled services are not automatically enabled. Debian service-start policy is respected. Liquibase applies application schema migrations at startup. Back up the database while stopped before upgrading; automatic database rollback is not provided.

The old script installer and this package are alternatives. Fresh installation refuses an `APRSWC_INSTALL_DIR` entry in `/etc/environment` or a service at `/etc/systemd/system/aprs-welcome-center.service`. Remove the old installation separately first. Do not run the old install/uninstall scripts against a package-managed installation. No automatic import or migration is performed.

```sh
sudo apt remove aprs-welcome-center
sudo apt purge aprs-welcome-center
```

Remove stops the service and removes packaged files but preserves configuration and all data. Purge additionally removes the generated configuration and debconf/systemd-helper state. **Both preserve database, logs, temp directories and the aprswc account**, so retained files keep their ownership. Delete retained data separately only when no longer needed. On reinstall after removal, preserved service configuration is not automatically enabled/started; use systemctl explicitly.

This is a downloadable package, not an APT repository. Installing it does not enable discovery of future releases. The same `.deb` can later be indexed and distributed by a signed APT repository.

## Validation

Every `-Pdeb ... verify` checks archive layout, package metadata/version, root ownership, executable/file modes, LF script contents, exact JAR checksum, and inclusion of Boot classes and jSerialComm. This is structural validation, not a substitute for Linux lifecycle testing.

Before publishing, test in disposable Debian 13 amd64 and arm64 machines: `lintian <package>`, `dpkg-deb --info`, fresh interactive and noninteractive installs, custom port/directories, real serial enumeration, upgrade with a database and modified configuration, upgrade while disabled/stopped, removal/reinstall, purge with retained data, legacy-install refusal, and service-start denial via `policy-rc.d`. Verify `http://localhost:<port>/api/v1/application-version`, absence of duplicate running instances, and no native-loader errors. Shell syntax checks: `sh -n` on each control script and launcher.
