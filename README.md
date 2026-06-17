# logpipe

An Apache access log pipeline for importing, managing and analysing web server logs, with optional synchronisation of LinkedIn click events to EspoCRM.

## Overview

logpipe reads Apache combined-format access log files, parses them, and stores the records in a MySQL database. Configurable ignore and delete rules let you filter out noise (bots, internal IPs, irrelevant URLs) so that analytics queries only see real traffic.

A separate command (`sync-crm`) identifies LinkedIn tracking clicks in the stored logs and pushes them as activity records into EspoCRM, linking them to the appropriate lead.

## Requirements

- Java 25
- Maven 3.x (for building)
- MySQL database
- SSH access to the web server (for `get-logs.sh` download step)

## Building

```bash
./rebuild.sh
```

This runs `mvn -q -DskipTests package` and produces `target/logpipe-1.0.0.jar`.

## Configuration

Copy `config/secrets.properties.example` to `config/secrets.properties` and fill in your values:

```properties
common.jakarta.persistence.jdbc.url=jdbc:mysql://yourserver:3306/yourdb
common.jakarta.persistence.jdbc.user=youruser
common.jakarta.persistence.jdbc.password=yourpassword

espocrm.host=https://your-instance.espocloud.eu/
espocrm.apiKey=your-api-key
```

The secrets file is never bundled in the JAR. Its location defaults to `config/secrets.properties` relative to the working directory. Override with the `S4APPS_SECRETS` environment variable if needed.

## Usage

### Typical daily run

```bash
./get-logs.sh
```

With no arguments this downloads fresh log files from the server, imports them, and deletes records older than 180 days.

### get-logs.sh options

```
--download    Download log files from the web server
--import      Parse and import log files into the database
--rebuild     Re-evaluate all ignore/delete rules against stored data
--check       Validate database integrity
--delete-old  Delete records older than 180 days
--load-crm    Push LinkedIn click events to EspoCRM
--version     Print the JAR version and build timestamp, then exit
--quiet       Suppress all console output
--log         Append output to a dated log file
--debug       Enable DEBUG level Java logging for all commands
```

`get-logs.sh` checks for a stale JAR before doing any work and exits with a clear error
message if the JAR needs rebuilding.

Defaults if no options are given: `--download --import --delete-old`

### Running individual commands via run.sh

```bash
./run.sh import access.log access.log.1
./run.sh rebuild
./run.sh check
./run.sh delete-old --days 90
./run.sh sync-crm --start 2024-01-01
./run.sh version
./run.sh --help
./run.sh <command> --help
```

Prefix with `--debug` or `--info` to control log verbosity:

```bash
./run.sh --debug import access.log
```

## Commands

### import
Parses one or more Apache combined-format log files and inserts the records into the database. Duplicate rows (same content hash) are silently skipped, making it safe to re-import the same file.

### rebuild
Re-evaluates all ignore and delete rules against every record currently in the database. Run this after changing the ignore/delete configuration tables to backfill the flags on existing rows.

### check
Validates database integrity — checks that no rows match a delete rule without having been deleted, that ignore flags are consistent with the rule tables, and that the `ignoreReason` bitmask matches the individual boolean flag columns.

### delete-old
Deletes records older than a given number of days (default 180). Accepts `--days N` to override.

### version
Prints the version number and build timestamp embedded in the JAR at compile time. Useful
for confirming which build is actually running, particularly when `get-logs.sh` is invoked
via a symlink from `~/bin`.

### sync-crm
Finds Apache log rows that represent LinkedIn tracking clicks (query string `u=<uniqueId>`) and have not yet been synced, looks up the corresponding lead in EspoCRM, and creates a `Click` activity record. Accepts `--start` and `--end` date filters.

## Database schema

The database is managed externally. Hibernate validates the schema on startup (`hbm2ddl.auto=validate`) and will refuse to start if the schema does not match the entity definitions.

Key tables:

| Table | Purpose |
|---|---|
| `ApacheLogs` | One row per parsed log entry |
| `IgnoreIp` / `IgnoreUrl` / `IgnoreServer` / `IgnoreMethod` | Rules for flagging rows to exclude from analytics |
| `DeleteIp` / `DeleteUrl` / `DeleteServer` / `DeleteMethod` | Rules for physically removing matching rows |
| `ProcessedLogs` | Tracks which `ApacheLogs` rows have been synced to EspoCRM |

## Ignore vs Delete rules

- **Ignore** — the row is kept in the database but marked with an `ignoreReason` bitmask. Analytics queries filter on `ignoreReason = 0`. Use this for known bots, internal IPs, or uninteresting URLs where you still want to retain the data.
- **Delete** — the row is physically removed. Use this for traffic you never want to keep (e.g. vulnerability scanners, automated health checks).

After adding or changing rules, run `./run.sh rebuild` to apply them to existing data.

### ignoreReason bitmask

`ignoreReason` is the OR of all applicable flag values. Each flag also has a dedicated
boolean column on `ApacheLogs` for simpler querying.

| Value | Constant | Boolean column | Meaning |
|---|---|---|---|
| 2 | `REASON_IP` | `ignoreIp` | IP matched an `IgnoreIp` rule |
| 4 | `REASON_URL` | `ignoreUrl` | URL prefix matched an `IgnoreUrl` rule |
| 8 | `REASON_SERVER` | `ignoreServer` | Server/referer matched an `IgnoreServer` rule |
| 16 | `REASON_METHOD` | `ignoreMethod` | HTTP method matched an `IgnoreMethod` rule |
| 32 | `REASON_BOT` | `ignoreBot` | User-agent identified as a bot |

Bot detection is code-only (no database rule table). `RowStringStorage.ignoreBot()` flags
a row if the user-agent string contains `bot`, `crawler`, or `spider` (case-insensitive),
covering the most common crawlers: Googlebot, Bingbot, YandexBot, GPTBot, ClaudeBot,
AhrefsBot, LinkupBot, Baiduspider, and others.

After adding the `ignoreBot` column or modifying bot detection logic, run
`./run.sh rebuild` to backfill all existing rows.

## Project structure

```
logpipe/
├── get-logs.sh                  # Main user entry point (download → import → clean up)
├── run.sh                       # Thin wrapper that invokes the JAR
├── rebuild.sh                   # Builds the fat JAR via Maven
├── config/
│   ├── secrets.properties       # Live credentials (gitignored)
│   └── secrets.properties.example
└── src/main/java/com/s4apps/logpipe/
    ├── Main.java                 # Picocli entry point; registers all subcommands
    ├── LogRepository.java        # All database access
    ├── ConfigRepository.java     # Loads ignore/delete rules from the database
    ├── ConfigData.java           # Immutable record holding the loaded rules
    ├── RowStringStorage.java     # Holds one parsed log line as strings
    ├── SecretsConfig.java        # Loads credentials from secrets.properties
    ├── ToolsAndConstants.java    # Shared constants and utilities
    ├── command/                  # One class per subcommand
    │   ├── ImportCommand.java
    │   ├── RebuildCommand.java
    │   ├── CheckCommand.java
    │   ├── DeleteOldCommand.java
    │   ├── SyncCrmCommand.java
    │   └── VersionCommand.java
    ├── crm/                      # EspoCRM HTTP client
    │   ├── EspoCrmConnection.java
    │   └── LinkedInAction.java
    └── model/                    # JPA entities
        ├── ApacheLog.java
        ├── ProcessedLog.java
        ├── IgnoreIp.java  (+ Url, Server, Method)
        └── DeleteIp.java  (+ Url, Server, Method)
```
