# Favori Foto – Spring Boot backend

Spring Boot 3 / Java 17 API for Favori Foto.

## Requirements
JDK 17+ and Maven 3.9+.

## Run (local, H2 file database in `./data`)
```
cp .env.example .env      # first time only
mvn spring-boot:run
```
API listens on `LOCAL_URL` (default http://localhost:8000).

## Environments
`SPRING_PROFILES_ACTIVE` in `.env` selects `local` or `develop`.
- `local`:   `LOCAL_PORT`, `LOCAL_URL`, `LOCAL_DB_URL`
- `develop`: `DEVELOP_PORT` (falls back to `PORT`), `DEVELOP_URL`, `DEVELOP_DB_URL/USER/PASSWORD` (PostgreSQL)

`*_URL` is the public base URL embedded in guest QR links. Real OS environment variables override `.env`.

## Authentication
| Who | How | Can do |
|---|---|---|
| Guest | QR link token (`/guest?token=…`) | view own turn, answer survey, rate |
| Staff | name + password (`/api/staff/login`, cookie `favori_staff`) | board, attendance, guest QR links |
| Manager | one shared password (`/api/manager/*`, cookie `favori_manager`) | everything staff can, plus rooms, staff accounts, stored data |

The manager account is created once via the app (**Thiết lập quản lý**); staff accounts are created by the manager. Sessions last 12 hours and are stored in the database (`auth_session`, token hashed), so they survive restarts and redeploys; expiry slides while in use. Five wrong logins from one address blocks that address for 15 minutes.

## Live board (multi-device)
Several staff devices share one board without overwriting each other:
- Every board change bumps a `revision`. `GET /api/state?since=N` returns `{unchanged:true}` while the board is still at revision N, so clients can poll cheaply (the Next.js app polls every 2 s).
- Changes are small atomic actions, each validated against the *current* board under a row lock and answered with the new board (`{"state": {..., "revision": N}}`):
  `POST /api/board/bookings` · `/api/board/rounds/{number}/start|finish|expire` · `/api/board/rounds/{number}/move` (`override:true` = manager) · `POST /api/attendance` (also updates the on-shift list).
  Losing a race (slot just taken, round already started) returns `409` with a Vietnamese message.
- Ticket numbers are assigned by the server, so two devices can never hand out the same number.
- `POST /api/state` (replace the whole board) is kept for the old `index.html` and for seeding an empty board; if it carries `baseRevision` and that is stale it is refused with `409`.

## Online booking
Each studio has a public booking link (`/book/<code>` in the frontend, `/api/public/studios/<code>` here). It is off until an admin turns it on under **Studio Admin → Online Booking** and adds at least one package.
- Guests can book for today only, at least 30 minutes ahead (`GuestBookingService.LEAD_MINUTES`). Staff are not limited.
- With payment on, the time is held for 10 minutes while the guest transfers money. There is no bank feed: staff check the transfer and confirm it on the booking.
- Session length lives in `SessionDurationPolicy`: 7–10 minutes unless the room has a fixed time. Two or more shoots are summed and rounded up to a multiple of 5.

## Theme preview images
Set the five `R2_*` variables to store images in a Cloudflare R2 bucket. `R2_PUBLIC_BASE_URL` is the bucket's public address (custom domain or `r2.dev` URL). With all five empty, images are kept in `LOCAL_MEDIA_DIR`, which is meant for development.

## API docs (Swagger)
Swagger UI: `<URL>/swagger-ui.html` (local: http://localhost:8000/swagger-ui.html). The raw OpenAPI document is at `/v3/api-docs`.

To call protected endpoints from the page, run `POST /api/staff/login` (or `/api/manager/login`) with *Try it out*; the server sets an HttpOnly cookie and the browser sends it on later calls from the same page. (The padlock icons are informational: Swagger UI cannot set cookies itself.)

Set `SWAGGER_ENABLED=false` to turn both the UI and `/v3/api-docs` off, recommended for a public production deployment.

## Database migrations
Flyway owns the schema: add `src/main/resources/db/migration/V<n>__description.sql` (portable SQL for both H2 and PostgreSQL). Hibernate only validates (`ddl-auto: validate`). Never edit a migration that has already been applied.

## Deploy
Build with `backend/Dockerfile` (build context is `backend/`) or run via the root `docker-compose.yml`. The `develop` profile reads `DEVELOP_PORT` (fallback `PORT`), `DEVELOP_URL`, and `DB_HOST/DB_PORT/DB_NAME/DEVELOP_DB_USER/DEVELOP_DB_PASSWORD`.

## Tests
`mvn test`
