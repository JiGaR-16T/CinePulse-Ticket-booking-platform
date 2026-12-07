# CinePulse — Development Environment Inventory (Current Working Machine)

**Generated:** 2026-12-07  
**Repository:** `https://github.com/JiGaR-16T/CinePulse-Ticket-booking-platform.git`  
**Verified Scope:** Prompts #1–#21 complete (commit `c55b6137ad30b0211699a1020626153c47217494` + working tree updates through Prompt #21; push to Git before switching machines)  
**Target Architecture Stack (Spec `research/bms_dbms.txt` `v2.14`):** Java 21 + Spring Boot `4.2.0` + PostgreSQL 16 + Redis 7 + Flyway `12.11.0` + React 19 + Vite `8` + TypeScript `6` + Tailwind CSS `v4` + Docker Compose (Capacitor 8 Android app is next in Prompt #22)

---

## 1. Host OS, Shell & Virtualization

| Component | Observed Value on Current Laptop | Notes for New Machine |
|---|---|---|
| Operating System | `Microsoft Windows 11 Home Single Language`, `10.0.26300` (Build `26300`), `64-bit` (`AMD64`) | Windows 11 64-bit (Home or Pro) with hardware virtualization enabled |
| CPU Logical Cores | `16` (`NUMBER_OF_PROCESSORS=16`) | Sufficient headroom for Testcontainers concurrency & Vite builds |
| Primary Shell | Windows PowerShell `5.1.26100.9818` (`Desktop`) | All CinePulse PowerShell scripts support PowerShell 5.1 |
| POSIX Shell | GNU `bash` `5.3.9(1)-release (x86_64-pc-cygwin)` via `C:\Program Files\Git\usr\bin\bash.exe` | Installed automatically by Git for Windows |
| WSL Subsystem | WSL `2` enabled (`Default Distribution: Ubuntu`, `Default Version: 2`, state `Stopped`) | Required for Docker Desktop `desktop-linux` WSL 2 backend |

---

## 2. Core Toolchain Inventory (Required Now — Prompts #1–#21)

### 2.1 Git & Line-Ending Toolchain

| Tool | Observed Version / Value | Install Path / Config Scope |
|---|---|---|
| Git for Windows | `2.54.0.windows.1` | `C:\Program Files\Git\cmd`, `C:\Program Files\Git\mingw64\bin`, `C:\Program Files\Git\usr\bin` |
| Git Credential Manager | `2.7.3+5fa7116896c82164996a609accd1c5ad90fe730a` | `credential.helper=manager` (`C:/Program Files/Git/etc/gitconfig`) |
| `core.autocrlf` | `true` (`C:/Program Files/Git/etc/gitconfig`) | Overridden safely by repo `.gitattributes` (`*.sh text eol=lf`, `*.cmd`/`*.bat` `text eol=crlf`) |
| OpenSSL | `OpenSSL 3.5.6` (`7 Apr 2026`) | `C:\Program Files\Git\mingw64\bin\openssl.exe` |
| `curl` | `curl 8.22.0 (Windows)` (`libcurl/8.22.0 Schannel zlib/1.3.2`) | `C:\windows\system32\curl.exe` |

### 2.2 Java & Maven Toolchain

| Component | Observed Version / Path | Notes |
|---|---|---|
| JDK Distribution | Eclipse Adoptium Temurin `21.0.13.1+2-LTS` (`openjdk version "21.0.13.1" 2026-11-17 LTS`) | `javac 21.0.13.1` |
| JDK Install Directory | `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot` | On Machine `PATH`; User `JAVA_HOME` points here (`Machine JAVA_HOME` unset) |
| Global Maven (`mvn`) | **NOT INSTALLED** (`NOT_FOUND`) | Intentionally not required |
| Apache Maven Wrapper | `wrapperVersion=3.3.2` (`backend/.mvn/wrapper/maven-wrapper.jar`) | Configured in `backend/.mvn/wrapper/maven-wrapper.properties` |
| Bootstrapped Maven | `Apache Maven 3.9.9` (`apache-maven-3.9.9-bin.zip`) | Auto-downloaded on first `.\mvnw.cmd` execution into `%USERPROFILE%\.m2\wrapper\dists\` |

### 2.3 Node.js & Frontend Toolchain

| Component | Observed Version / Path | Notes |
|---|---|---|
| Node.js | `v26.7.0` (`C:\Program Files\nodejs\node.exe`) | On Machine `PATH` |
| npm | `11.19.0` | Bundled with Node.js |
| Version Manager (`nvm`/`fnm`/`volta`/`corepack`) | **NOT INSTALLED** (`NOT_FOUND`) | Direct Node.js installer used |
| `pnpm` / `yarn` | **NOT INSTALLED** (`NOT_FOUND`) | CinePulse uses `npm` + `frontend/package-lock.json` (`lockfileVersion: 3`) |
| Repo Version Pins | No `.nvmrc`, `.node-version`, or `"engines"` in `frontend/package.json` | Documented exact target is Node.js `v26.7.0` / npm `11.19.0` |

### 2.4 Container & Database Runtime (Docker Desktop)

| Component | Observed Version / Value | Notes |
|---|---|---|
| Docker Engine / CLI | Server `29.10.1`, Client `29.10.1` (API `1.57`) | Installed at `C:\Users\ankus\AppData\Local\Programs\DockerDesktop\resources\bin` (standard machine installs use `C:\Program Files\Docker\Docker\resources\bin`) |
| Docker Compose | `v5.8.1` (`docker compose` plugin v2/v5 CLI) | Used by `infra/docker-compose.yml` |
| Docker Context | `desktop-linux` | WSL 2 Linux container backend |
| Allocated Docker Resources | `MemTotal`: `2056450048` bytes (~`1.915 GiB`), `NCPU`: `16` | Verified sufficient for `postgres:16-alpine` Testcontainers + Compose PG16/Redis7 (`~2 GB` minimum recommended; `4 GB` comfortable) |
| Standalone `psql` / `pg_ctl` / `redis-server` | **NOT INSTALLED** (`NOT_FOUND`) | All PostgreSQL 16 and Redis 7 usage runs inside Docker containers |

---

## 3. IDE & Editor Tooling

| Tool | Observed Status | CinePulse Project Requirement |
|---|---|---|
| Antigravity IDE | Installed (`AppData\Local\Programs\Antigravity IDE\bin`) | Primary AI coding environment |
| Visual Studio Code | Installed (`C:\Program Files\Microsoft VS Code\bin\code.cmd`) | Optional editor; repo includes `.vscode/settings.json` (`java.compile.nullAnalysis.mode=automatic`) |
| IntelliJ IDEA (`idea64`) | **NOT INSTALLED** (`NOT_FOUND`) | Optional; not required |
| PyCharm `2026.2.4` / Python `3.14.0` | Installed on host | **NOT used by CinePulse** (personal/other work) |
| MySQL Server `8.0` (`Program Files\MySQL\...`) | On Machine `PATH` | **NOT used by CinePulse** (CinePulse uses PostgreSQL 16 in Docker) |
| VS Code Installed Extensions (`%USERPROFILE%\.vscode\extensions`) | `batisteo.vscode-django`, `formulahendry.code-runner`, `ms-python.*` | Host Python/Django extensions; **not** CinePulse Java/TS requirements |

---

## 4. Resolved Application Dependencies (Maven & npm)

### 4.1 Backend (`backend/pom.xml` & Resolved `dependency:tree`)

Parent POM: `org.springframework.boot:spring-boot-starter-parent:4.2.0` (`<java.version>21</java.version>`).

| Group:Artifact | Resolved Version | Scope / Role |
|---|---|---|
| `org.springframework.boot:spring-boot-*` | `4.2.0` | WebMVC, Validation, Security, OAuth2 Resource Server, Data JPA, Data Redis, Flyway, Actuator, Test |
| `org.springframework.security:spring-security-*` | `7.2.0` | Auth & OAuth2 resource server (`spring-security-oauth2-jose:7.2.0`) |
| `com.nimbusds:nimbus-jose-jwt` | `10.9.1` | JWT signing/verification library (via Security BOM) |
| `org.hibernate.orm:hibernate-core` | `7.4.15.Final` | JPA provider |
| `org.hibernate.validator:hibernate-validator` | `9.1.6.Final` | Bean validation (`jakarta.validation`) |
| `tools.jackson.core:jackson-databind` | `3.1.8` | Jackson 3 (`jackson-annotations:2.21`) |
| `org.apache.tomcat.embed:tomcat-embed-core` | `11.0.27` | Embedded Servlet container |
| `org.flywaydb:flyway-core` + `flyway-database-postgresql` | `12.11.0` | Database schema migrations (`V1__baseline.sql`, `V2__reference_roles.sql`, dev `V100__dev_seed_data.sql`) |
| `org.postgresql:postgresql` | `42.7.14` | PostgreSQL JDBC driver (`runtime`) |
| `io.lettuce:lettuce-core` | `7.8.0.RELEASE` | Redis client |
| `org.springdoc:springdoc-openapi-starter-webmvc-ui` | `3.2.1` | OpenAPI / Swagger UI |
| `io.github.resilience4j:resilience4j-spring-boot4` | `2.4.0` | Circuit breaker, retry, rate limiter, bulkhead |
| `org.junit.jupiter:junit-jupiter` | `6.1.3` | Unit & integration test runner |
| `org.mockito:mockito-junit-jupiter` | `5.24.0` | Mocking (`test`) |
| `org.testcontainers:testcontainers` / `-junit-jupiter` / `-postgresql` | `2.0.5` | Real PostgreSQL 16 integration testing (`test`) |
| `org.wiremock:wiremock-standalone` | `3.13.2` | HTTP stubbing (`test`) |
| `com.tngtech.archunit:archunit-junit5` | `1.5.1` | Modular boundary architecture tests (`test`) |
| `org.apache.maven.plugins:maven-failsafe-plugin` | `3.6.1` | Runs `**/*IT.java` during `integration-test` / `verify` |

### 4.2 Frontend (`frontend/package.json` & `frontend/package-lock.json`)

`package-lock.json`: `lockfileVersion: 3`, `349` package entries (`node_modules` has `238` top-level directories).

| Package | `package.json` Range | `package-lock.json` Exact Version | Kind |
|---|---|---|---|
| `react` / `react-dom` | `^19.3.1` | `19.3.1` | Runtime |
| `react-router-dom` | `^7.18.7` | `7.18.7` | Runtime |
| `axios` | `^1.22.0` | `1.22.0` | Runtime |
| `jsqr` | `^1.4.0` | `1.4.0` | Runtime (pure-JS QR fallback for scanner `5.14`) |
| `qrcode.react` | `^4.2.0` | `4.2.0` | Runtime |
| `vite` | *(peer / resolved)* | `8.4.1` | Dev (`@vitejs/plugin-react` `^6.3.1`) |
| `typescript` | `~6.0.3` | `6.0.3` | Dev (constrained `<6.1.0` for `typescript-eslint`) |
| `tailwindcss` / `@tailwindcss/vite` | `^4.3.5` | `4.3.5` | Dev |
| `vitest` | `^5.1.2` | `5.1.2` | Dev |
| `eslint` | `^10.16.0` | `10.16.0` | Dev |
| `typescript-eslint` | `^8.74.0` | `8.74.0` | Dev |
| `@testing-library/react` | `^16.3.3` | `16.3.3` | Dev |
| `jsdom` | `^31.0.1` | `31.0.1` | Dev |
| `msw` | `^3.0.9` | `3.0.9` | Dev (Mock Service Worker HTTP tests) |
| `axe-core` | `^4.14.1` | `4.14.1` | Dev (automated a11y checks) |

---

## 5. Docker Images, Containers & Volumes Inventory

| Artifact Type | Name / Tag | Size | Role | Migrate to New Laptop? |
|---|---|---|---|---|
| Image | `postgres:16-alpine` | `420 MB` | Docker Compose & Testcontainers PostgreSQL 16 DB | **PULL fresh** (`docker compose pull` / Testcontainers) |
| Image | `redis:7-alpine` | `58.5 MB` | Docker Compose Redis 7 cache/locks (`256mb`, `noeviction`) | **PULL fresh** (`docker compose pull`) |
| Image | `testcontainers/ryuk:0.14.0` | `4.83 MB` | Auto-pulled Testcontainers resource reaper | **AUTO-PULLED** during `mvnw.cmd clean verify` |
| Image | `hello-world:latest` | `25.9 kB` | Docker engine smoke test only | **PULL fresh** (`docker run --rm hello-world`) |
| Containers & Volumes | `cinepulse-audit-*`, `cinepulse_audit_*` | — | Local dev/audit PostgreSQL & Redis state | **DO NOT COPY** — recreate cleanly on new laptop |

---

## 6. Local Caches & Machine-Local Files (Never Copy Between Machines)

- Maven local cache (`%USERPROFILE%\.m2\repository`): `2,701` files (`186.5 MB`).
- Maven Wrapper distribution (`%USERPROFILE%\.m2\wrapper\dists\apache-maven-3.9.9-bin`).
- npm local cache (`%LOCALAPPDATA%\npm-cache`): `9,812` files (`1,278.5 MB`, started `2026-09-17` prior to CinePulse).
- Frontend dependencies (`frontend/node_modules`): `238` top-level directories (gitignored).
- Backend build artifacts (`backend/target`): compiled classes, shaded boot JAR, Surefire/Failsafe XML reports (gitignored).
- Local DB password secrets (`infra/secrets/*.txt`): `postgres_password.txt`, `migrator_password.txt`, `app_password.txt`, `role_manager_password.txt` (gitignored; generate freshly per machine).

---

## 7. Future Mobile Phase Only (Prompt #22 — Capacitor 8 Android APK)

- `frontend/package.json` contains **zero** `@capacitor/*` dependencies today.
- Host machine currently has `Google.PlatformTools` (`adb.exe`, `USER:ANDROID_HOME`) and global `@mobilenext/mobile-mcp@1.0.20` (for Antigravity Mobile MCP testing), **not** Android Studio or Gradle.
- Android Studio, Android SDK platforms/build-tools, Gradle, and `@capacitor/{core,cli,android}@8.6.2` become required only when executing the later Capacitor Android build prompt.

---

## 8. Reconstructed Installation & Cache Timeline (Honest Attribution)

Based on directly observed filesystem/artifact timestamps and saved `docs/progress/` logs:
1. `2026-09-17 13:45`: `%LOCALAPPDATA%\npm-cache` already existed on the host from prior Node.js work.
2. `2026-12-03 22:19`: `research/bms_dbms.txt` present in workspace.
3. `2026-12-03 22:27`: Eclipse Adoptium Temurin `jdk-21.0.13.10002-hotspot` installed; `22:34` Maven Wrapper `3.3.2` + Maven `3.9.9` bootstrapped into `.m2\wrapper`.
4. `2026-12-03 22:45–23:48`: `frontend/node_modules` installed (`npm ci`), `infra/secrets/*.txt` generated (`22:56`), Maven dependencies populated `.m2\repository` (`23:48`), Docker Desktop + WSL 2 `Ubuntu` configured and used on `2026-12-04 00:16–00:55` for Testcontainers (`57/57`) and isolated Compose verification (`postgres:16-alpine` + `redis:7-alpine`).
5. *Historical Uncertainty Note:* Exact original download timestamps/installer flags for Git, Node.js, VS Code, Docker Desktop, and WSL 2 cannot be verified from repo logs alone because they were installed/managed outside the repository or in earlier user sessions.
