# Favori Foto – Next.js frontend

Next.js 16 (App Router) + TypeScript + Ant Design 6. It replaces the single-file `../index.html` and talks to the Spring Boot API in `../backend`.

## Run
```
cd frontend
cp .env.example .env.local     # first time only
npm install
npm run dev                    # http://localhost:3000   (production: npm run build && npm start)
```
Start the backend too (`cd ../backend && mvn spring-boot:run`, port 8000 by default).

## Environment
| Variable | Meaning |
|---|---|
| `BACKEND_URL` | Base URL of the Spring Boot backend, no trailing slash. Default `http://localhost:8000`. |

The browser only ever calls `/api/*` on the frontend's own address; `next.config.mjs` proxies those calls to `BACKEND_URL`. That keeps the backend's HttpOnly login cookies first-party, so no CORS or cookie changes are needed on the backend.

Next.js resolves these rewrites when it **builds**, not when it starts: after changing `BACKEND_URL`, re-run `npm run build` (or restart `npm run dev`). In Docker it is a build argument (see `Dockerfile` and `../docker-compose.yml`).

## Pages
- `/` – staff app (login → rooms, timeline, shifts, cleaning reminder, manager tools, guest preview)
- `/guest?token=…` – what a guest sees after scanning a QR code (no login, no staff UI)

## Live updates
Staff devices stay in sync: the app polls `GET /api/state?since=<revision>` every 2 seconds (paused while the tab is hidden, and refreshed immediately when it becomes visible or the network returns). Actions (book, start, finish, move, clock in/out) are sent to the backend as they happen and the answer replaces the local board, so a slot taken on another device is refused with a message instead of being overwritten. Guests already refresh their own page every 4 seconds.

## Layout
```
src/app            routes, global CSS, fonts
src/context        AuthContext (staff/manager sessions), QueueContext (board state + actions)
src/lib            queue.ts (pure scheduling rules), time.ts, api.ts, types.ts
src/components     shell, staff panel, guest flow, dialogs (components/modals)
```
Scheduling rules (10-minute rounds, one round at a time per room, 10-minute spacing within a room, who may start next) live in `src/lib/queue.ts` as pure functions.

## Responsive
Desktop: full sidebar, two-column board. ≤ ~990px: sidebar collapses to an icon rail and columns stack. ≤ 620px: single column, dialogs fill the screen width, the timeline scrolls horizontally.
