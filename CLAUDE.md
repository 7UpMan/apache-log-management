# Claude context for logpipe

## What this project is

A Java 25 / Maven command-line tool that:
1. Parses Apache combined-format access log files and stores them in MySQL
2. Applies configurable ignore/delete rules to filter noise from analytics
3. Syncs LinkedIn tracking clicks from the stored logs to EspoCRM

Owner: mat (s4apps.com). Single-developer project.

## Tech stack

- Java 25, Maven, fat JAR via Maven Shade Plugin
- Picocli 4.7.5 — single entry point (`Main`) with subcommand dispatch
- Jakarta Persistence 3.1 + Hibernate 6.4 + HikariCP — one persistence unit (`processlog`)
- MySQL (server hostname: `s4svr`)
- SLF4J + Logback — the only logging framework (JUL was removed)
- JUnit 5

## Build and run

```bash
./rebuild.sh        # builds target/logpipe-1.0.0.jar
./run.sh --help     # verify the JAR works
./get-logs.sh       # main user entry point
```

`run.sh` will exit with an error if the JAR is missing or older than the source.

## Key architectural decisions (and why)

- **Single persistence unit** (`processlog`) — the project was merged from two codebases (`process-logs` and `lead-manager`) that originally used separate units (`legacyPU`, `modernPU`) to protect schema independence. Now they are one project so only one unit is needed.
- **`LogRepository`** — all DB access goes through this one class. There are no separate repository classes per entity; the project is small enough that one class is appropriate.
- **`ConfigRepository`** — short-lived: opens a `LogRepository`, loads ignore/delete rules, closes it. The rules are returned as an immutable `ConfigData` record and the DB connection is released.
- **No schema management** — Hibernate is set to `validate` only. The schema is managed externally. Do not change `hbm2ddl.auto`.
- **Secrets outside the JAR** — `config/secrets.properties` is never on the classpath. Location can be overridden with the `S4APPS_SECRETS` env var.
- **Debug logging at the shell level** — `./run.sh --debug <command>` sets JVM system properties that `logback.xml` reads. There are no `--debug`/`--info` flags on individual commands.

## Package structure

```
com.s4apps.logpipe
├── Main.java                 # Picocli root command
├── LogRepository.java        # All DB access (ApacheLog + ProcessedLog CRUD, all queries)
├── ConfigRepository.java     # Loads ignore/delete rules; short-lived
├── ConfigData.java           # Immutable record: lists of ignore/delete rules
├── RowStringStorage.java     # One parsed log line as strings; applies ignore/delete logic
├── SecretsConfig.java        # Reads config/secrets.properties
├── ToolsAndConstants.java    # SHA-256 hashing, CSV escaping, shared constants
├── command/                  # One Picocli @Command class per subcommand
│   ├── ImportCommand.java    # Parses log files → DB; contains process1Line() parser
│   ├── RebuildCommand.java   # Re-applies ignore/delete rules to all stored rows
│   ├── CheckCommand.java     # Validates DB integrity (flag consistency, delete rule matches)
│   ├── DeleteOldCommand.java # Purges rows older than N days (default 180)
│   ├── SyncCrmCommand.java   # Finds LinkedIn clicks → creates EspoCRM actions
│   └── VersionCommand.java   # Prints version and build timestamp from version.properties
├── crm/
│   ├── EspoCrmConnection.java  # HTTP client for EspoCRM REST API v1 (X-Api-Key auth)
│   └── LinkedInAction.java     # EspoCRM entity: Click / PastedText actions
└── model/                    # JPA entities (schema is external — validate only)
    ├── ApacheLog.java
    ├── ProcessedLog.java
    ├── IgnoreIp/Url/Server/Method.java
    └── DeleteIp/Url/Server/Method.java
```

## How the log parser works

`ImportCommand.process1Line()` walks each character, tracking `[ ]` and `" "` context to split Apache combined log lines into fields. Field 4 (date) is reformatted to `yyyy-MM-dd HH:mm:ss` UTC. Field 5 (request line) is split into method, url, queryString, httpVersion. The parsed fields are pushed into `RowStringStorage` via `pushCol()` in order.

Each row's primary key is a SHA-256 hash of all its field values, making re-import of the same file safe (duplicates are silently skipped).

## Ignore vs delete rules

- **Ignore**: row is kept, `ignoreReason` bitmask is set (IP=2, URL=4, server=8, method=16, bot=32). Analytics queries filter `WHERE ignoreReason = 0`.
- **Delete**: row is physically removed.
- Rules use prefix matching for URLs and servers, exact matching for IPs and methods.
- **Bot detection** is code-only (no rule table). `RowStringStorage.ignoreBot()` checks the user-agent for `bot`, `crawler`, or `spider` (case-insensitive) and sets `REASON_BOT=32` / `ignoreBot=true`.
- After changing rules or bot detection logic, run `./run.sh rebuild` to backfill existing rows.

## sync-crm specifics

- Only processes rows where `ignoreReason = 0` and `queryString LIKE 'u=%'`
- Skips rows already in `ProcessedLogs`
- Looks up the `uniqueId` in EspoCRM to find the associated lead; prefers `PastedText` action type over others when multiple matches exist
- Creates a `Click` LinkedInAction in EspoCRM and records the row in `ProcessedLogs`
- Per-row transaction: commits on success, rolls back on error, continues to next row

## Things to be aware of

- `secrets.properties` contains live credentials — never commit it (it is gitignored)
- The database is on `s4svr` — the container running this tool must be able to reach it
- `logback.xml` defaults to WARN on console, INFO to `application.log`. Use `--debug` or `--info` in `run.sh`/`get-logs.sh` to raise the level
- `run.sh` passes `--debug`/`--info` as JVM properties (`-DCONSOLE_LEVEL`, `-DAPP_LOG_LEVEL`) before the subcommand name
- The `import` command's `-v` flag controls verbose *progress* output (date ranges etc.), separate from logging
- Tests only cover `ImportCommand.process1Line()` and related parsing utilities — they do not require a database connection
