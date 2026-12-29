# Favori Foto

Multi-studio queue and operations platform where each photo **Studio** manages its own **Rooms**, **Bookings**, **Sessions**, **Shifts**, and **Tasks**, while **Guests** self-book through a **Booking Link** (or **Booking App**) and follow their live turn status from a reusable **QR Link**.

Canonical domain vocabulary lives in [GLOSSARY.md](GLOSSARY.md), and key architectural decisions live in [docs/adr/](docs/adr/).

---

## 1. System Architecture

```mermaid
flowchart LR
    subgraph Clients["Frontend — Next.js 16 + React 19 + Ant Design 6 (VI / EN, WCAG 2.1 AA)"]
        StaffUI["Studio Workspace\n/queue · /shifts · /guests · /admin"]
        BookingUI["Public Booking Link\n/book/[code]"]
        GuestQR["Public Guest QR Link\n/guest?token=..."]
        BookingApp["Cinema Booking App & Platform\n/explore · /platform (Planned — Gated)"]
    end

    subgraph Backend["Backend — Spring Boot 3.3.5 / Java 17"]
        API["REST API (/api/**)\nHttpOnly favori_session cookie\nStructured Error Codes"]
        Domain["Domain Services\nBookingPlacement · QueueBoardService\nGuestBookingService · QrLinkService\nShiftService · TaskService\nPure R4/R7 Scheduler (Planned)"]
        Clock["Authoritative Clock\nAsia/Ho_Chi_Minh (GMT+7)"]
    end

    subgraph Storage["Persistence & Media"]
        PG[("PostgreSQL 16\nFlyway Migrations (V1–V13+)")]
        Media["Cloudflare R2 or Local Disk\nTheme & Listing Images (≤ 5 MB)"]
    end

    StaffUI & BookingUI & GuestQR & BookingApp -->|Next.js /api proxy| API
    API --> Domain
    Domain --> Clock
    Domain --> PG
    Domain --> Media
```

### Core Architectural Properties
- **Multi-Studio Isolation (`ADR-0002`)**: Every tenant table carries `studio_id`. Authenticated requests derive `studioId` and role exclusively from the SHA-256-hashed `favori_session` `HttpOnly` cookie; public requests derive `studioId` from opaque tokens (`studio.booking_code`, `booking_checkout.token`, `qr_link.token`). Cross-studio access returns `404`.
- **Single-Writer Board & Concurrency (`ADR-0001`, `ADR-0004`, `ADR-0005`)**: Both **Staff** and online **Booking Link** bookings pass through one `BookingPlacement` module under an `OperatingDay` `PESSIMISTIC_WRITE` lock, sharing one daily ticket sequence (`#1, #2, …`). Moving forward (`ADR-0005`), PostgreSQL-native `btree_gist` exclusion constraints (`room_reservation`) and partial unique indexes enforce zero double-bookings and at most one active **Session** per **Room** and per **Booking** at the database layer.
- **Authoritative GMT+7 Time**: All **Operating Days**, rollover at `00:00 GMT+7`, **Session** countdowns, **Shifts**, and **Task** reminders use the server's injected `Asia/Ho_Chi_Minh` `Clock`; clients sync via `serverNow` offset.
- **Bilingual & Accessible UI**: `react-i18next` (`vi` default / `en`) with structured backend error codes (`{ code, params, message }`), responsive desktop sidebar / mobile bottom navigation, and automated `@axe-core/playwright` WCAG 2.1 AA checks.
- **Deployment**: Docker Compose orchestrates `postgres:16-alpine`, Spring Boot (`develop` profile, port `8080` / host `8000`), and Next.js (`3000`, proxying `/api` internally).

---

## 2. Main Features & Use Cases

### Roles & Permissions

| Role | Scope | Primary Use Cases |
| --- | --- | --- |
| **Owner Admin** | Single **Studio** | Sign up a new **Studio**, configure **Operating Hours** & **Rooms**, manage **Co-Admins** & **Staff**, manage **Themes**, **Packages**, & **Booking Link**, manage **Tasks** & **Task Tags**, inspect **Daily Reports** (CSV), manage **Listing** *(planned)*, delete **Studio**. |
| **Co-Admin** | Single **Studio** | Full operational control over **Staff**, **Rooms**, **Tasks** & **Task Tags**, **Queue Board** overrides, **Daily Reports**, and online booking settings (cannot modify **Owner Admin** or other **Co-Admins**). |
| **Staff** | Single **Studio** | Operate the **Queue Board**, create/edit/move **Bookings**, record **Arrivals**, **Call** / start / finish **Sessions**, verify online **Checkouts**, issue reusable **QR Links**, clock **Shifts** IN/OUT, tick & complete assigned **Tasks**, preview Guest screen. |
| **Guest** | Public (token-scoped) | Open a **Booking Link** (from **Studio** QR poster or **Booking App**), pick **Room**, **Theme**, **Package**, and time, complete **Checkout**, and track live queue status, animated countdowns, waiting survey, and post-visit rating/feedback on their **QR Link**. |
| **Platform Admin** *(planned)* | Cross-platform (no Studio queue access) | Sign in via `/login` (`admin`/`admin` default), review submitted **Listings** (`approve`, `reject`, `suspend`) on `/platform`. |

### Feature Modules

1. **Queue Board & Chained Bookings (`/queue`)**
   - Horizontal and Vertical (default `7:3` Timeline / Active Rooms) layouts with 1-minute precision timeline, live GMT+7 "Now" line, and single- or multi-**Room** chained **Bookings**.
   - **Shoot Count** duration policy: single shoot = `defaultDuration` (fixed) or `10 min` (flexible); 2+ shoots = summed minutes rounded up to a multiple of 5.
   - Server-driven `ON_AIR` → `REMIND` transitions, drift-free countdowns, chained overrun warnings, 2-minute idle next-guest reminders, and confirmation dialogs for terminal actions.
   - *Planned (`ADR-0005`)*: **Live Booking** vs **Fixed-Time Booking** split, **Arrival** tracking, **Call next** / **Finish & call next** R4 scheduler, **Missed Call** & 5-min **Arrival Window** late conversion, **Changeover** buffer, 30-second **Undo**, and **Pending Payments** verification inbox.
2. **Guest Self-Booking & Checkout (`/book/[code]`, `/admin/online-booking`)**
   - Studio-configurable **Booking Link** (rotatable code), per-**Room** **Themes** with preview images, **Packages** (**Shoot Count** + VND price), and optional VietQR transfer instructions.
   - Time-limited **Checkout** holds (10 min) that only mint a ticket number once payment is confirmed.
3. **Reusable Guest QR Link (`/guest?token=...`, `/admin/guest-preview`)**
   - One reusable link per **Booking**, active until 3 hours after the final **Session** ends.
   - Live status hero, animated per-digit countdowns, multi-**Room** itinerary, opt-in sound/vibration turn alerts, dismissible waiting survey, and post-visit 3-emoji rating + clearable feedback.
4. **Shifts & Assignable Studio Tasks (`/shifts`)**
   - GMT+7 **Shift** clock-in/out (self-service for **Staff**, assisted for Admins) with honest live on-duty list and worked-minutes log.
   - Unified **Tasks** card with colored **Task Tags** (removable default `Cleaning` tag + custom tags, 1 per **Task**), Staff assignment, persisted per-item todo checklists, optional repeating reminders (`None`, `30m`, `60m`, `2h`, `4h`) targeted strictly to the assigned **Staff**, 20-min snooze, and a separate **Today's Task History** card.
5. **Guests Directory & Daily Reports (`/guests`, `/admin/reports`)**
   - Searchable, filterable Guest visit history (Today-locked for **Staff**, multi-day for Admins) with quick **QR Link** modal.
   - Admin **Daily Reports** with Booking/Session KPIs, **Room** utilization (including archived **Rooms**), ratings, discovery sources, **Staff** **Shift** hours, and CSV export.
6. **Cinema Booking App & Listing Review (`/explore`, `/admin/listing`, `/platform`) *(Planned — Gated)***
   - Public Cinema-style discovery app browsing approved & visible **Listings** with live **Wait Estimates** (no duplicated queue data), linking directly into each **Studio**'s **Booking Link**, gated behind `BOOKING_APP_ENABLED`.

---

## 3. State of Entities, Use Cases & System

### Entity State Machines

#### `Session Status` (`session.status`)
```mermaid
stateDiagram-v2
    [*] --> WAITING : Booking created
    WAITING --> WAITING : Call recorded (called_at set) [Planned]
    WAITING --> ON_AIR : Staff starts Session (started_at)
    WAITING --> CANCELED : Staff cancels / 1h unarrived auto-close [Planned]
    WAITING --> NO_SHOW : Staff marks no-show / 2nd Missed Call [Planned]
    ON_AIR --> REMIND : Scheduled duration elapses (server clock)
    ON_AIR --> DONE : Staff finishes early (finished_at)
    REMIND --> DONE : Staff confirms finish (never auto-finished)
```

#### `Checkout` Lifecycle (`booking_checkout.status`)
- **Implemented (`V13` / `ADR-0004`)**: `OPEN` (10-min slot hold) → `COMPLETED` (Guest taps transfer confirmed → mints `Booking` with `payment_status = TO_VERIFY`) or `CANCELED` / lazy `EXPIRED`.
- **Planned (`ADR-0005`)**:
  - `OPEN` (strict 10-min hold for `FIXED_TIME`; no hold for `LIVE`) → expires cleanly to `EXPIRED`/`CANCELED` (no late confirm).
  - Guest taps "I've transferred" → `AWAITING_VERIFICATION` (extends hold to 30 min, visible only in Staff **Pending Payments** inbox, **not** on **Queue Board**).
  - Staff clicks **Confirm Payment** → `COMPLETED` (mints **Booking** + **QR Link**; redirects Guest).
  - Staff clicks **Reject** (or 30 min elapses) → `CANCELED` (releases `room_reservation`).

#### `Booking` Type & `Arrival` *(Planned — `ADR-0005`)*
- **`FIXED_TIME`**: holds `room_reservation` (`length + Changeover`) until finished, canceled, `no-show`, or converted. If unarrived past the 5-min **Arrival Window** or unanswered **Call** (3 min), Staff converts it to **`LIVE`** (releases `room_reservation`, keeps ticket `#` and **QR Link**, places behind already-arrived Live Guests).
- **`LIVE`**: holds no `room_reservation`; waits in the **Room**'s **Live Queue** with a 5-min **Wait Estimate** range. 1st **Missed Call** moves back 2 places; 2nd makes it `NO_SHOW`. Any unarrived `WAITING` **Booking** closes automatically as `CANCELED` 1 hour past `max(scheduled_start, created_at)`.

#### Other Entities
- **`Room`**: `active = true` ↔ `active = false` (Archived — blocked if active **Sessions** exist today; hard delete allowed only with zero historical **Sessions**).
- **`Task`**: `OPEN` ↔ `DONE`. Repeating **Tasks** (`reminderEnabled = true` + interval) cycle `UPCOMING` → `DUE` ↔ `SNOOZED` (20m) → **Mark done** (logs `studio_task_completion`, resets checklist ticks, schedules next cycle). Non-repeating **Tasks** move `OPEN` → `DONE` on **Mark done** (reopenable by Admin).
- **`Shift`**: Append-only `IN` / `OUT` events per **Operating Day**; live on-duty status and worked minutes are derived strictly from real event pairs.
- **`Listing Status`** *(Planned)*: `DRAFT` → `SUBMITTED` → `APPROVED` ↔ `SUSPENDED` (or `REJECTED` → `SUBMITTED`). Publicly visible only when `APPROVED` **and** Owner Admin toggle is ON.

### Current Implementation Status Matrix

| Area / Use Case | Status | Notes |
| --- | --- | --- |
| Multi-Studio Auth, Team RBAC (`OWNER_ADMIN`/`CO_ADMIN`/`STAFF`), Session Revocation | **Done** | `V5`, `AuthService`, `TeamService` |
| Flat **Rooms** (Archive/Restore/Reorder), GMT+7 **Operating Days**, Quick Setup | **Done** | `V6`, `RoomService`, `OperatingDayService` |
| **Queue Board**, 1-min Timeline, Chained **Bookings**, Timers, Moves & Overrides | **Done** | `V7`, `BookingPlacement`, `QueueBoardService` |
| Reusable **QR Link** (3h post-finish expiry), Animated Countdowns, Survey, Rating | **Done** | `V9`, `QrLinkService`, `GuestQueueView` |
| **Shifts** (GMT+7) & Unified Assignable **Tasks** with Colored **Task Tags** | **Done** | `V8`, `V12`, `ShiftService`, `TaskService`, `TaskTagService` |
| **Guests** Directory & Admin **Daily Reports** (CSV) + Guest Screen Preview | **Done** | `GuestsDirectoryService`, `AdminReportService` |
| Online **Booking Link**, **Themes**, **Packages**, VietQR **Checkout** (`V13`) | **Done (v1)** | `V13`, `GuestBookingService`, `BookingApp` |
| **Phase 0–1**: PostgreSQL-only cutover, `LIVE`/`FIXED_TIME`, `Arrival`, `Call`, `Missed Call`, `Undo`, `AWAITING_VERIFICATION` payment gate | **Planned** | Agreed in [ADR-0005](docs/adr/0005-postgres-live-queue-fixed-time-and-payment-gate.md) & [BOOKING_FEATUREPLAN_PLAN.md](docs/agents/BOOKING_FEATUREPLAN_PLAN.md) |
| **Phase 2**: Pure R4/R7 Scheduler & 5-min **Wait Estimate** Engine | **Planned** | Unit-tested against Scheduler Cases A–E |
| **Phase 3**: PostgreSQL `btree_gist` `room_reservation`, R6 Fixed-Time caps, 1h auto-cancel sweep | **Planned** | `V14+` PostgreSQL-native migrations |
| **Phase 4**: **Listing** Review, `PLATFORM_ADMIN`, Cinema **Booking App** (`/explore`, `/platform`) | **Planned (Gated)** | Behind `BOOKING_APP_ENABLED` release gate |

---

## 4. Running Locally & With Docker Compose

### Docker Compose (Recommended — PostgreSQL 16 + Backend + Frontend)
```bash
cp .env.example .env      # set POSTGRES_DB, POSTGRES_USER, POSTGRES_PASSWORD, ports
docker compose up --build
```
- Frontend: `http://localhost:3000`
- Backend API & Swagger UI: `http://localhost:8000` (`/swagger-ui.html`)
- Stop: `docker compose down` (add `-v` to wipe the Postgres volume for a clean `InitDb`).

### Run Services Individually
- **Backend** (Java 17 + Spring Boot 3.3.5): see [backend/README.md](backend/README.md)
- **Frontend** (Next.js 16 + React 19): see [frontend/README.md](frontend/README.md)
