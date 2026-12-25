# Favori Foto queue app

A queue management app for a photo studio. Staff manage rooms and 10-minute rounds, create guest QR links, and record guest ratings and feedback. Managers edit rooms, manage staff accounts and review stored records.

- `frontend/` – Next.js + Ant Design frontend (staff, manager and guest views); see [frontend/README.md](frontend/README.md)
- `index.html` – the original single-file frontend, still bundled into the backend image; superseded by `frontend/`
- `backend/` – Spring Boot 3 / Java 17 API that also serves `index.html` (see [backend/README.md](backend/README.md))
- `server.py` – the old Python prototype server; no longer used or deployed

## Run locally
```
cd backend
cp .env.example .env
mvn spring-boot:run
```
In a second terminal:
```
cd frontend
cp .env.example .env.local
npm install
npm run dev
```
Open http://localhost:3000 (the frontend proxies `/api` to the backend via `BACKEND_URL`). On first use, click **Thiết lập quản lý** to create the manager password, then use **Tài khoản nhân viên** to create staff logins. Staff sign in with those; guests only need their QR link.

## Run everything with Docker Compose
```
cp .env.example .env      # then set POSTGRES_PASSWORD
docker compose up --build
```
Open http://localhost:3000. This starts PostgreSQL (data in the `pgdata` volume), the Spring Boot API (`develop` profile) and the Next.js frontend, which proxies `/api` to the backend inside the compose network. The API is also published on http://localhost:8000. Stop with `docker compose down` (add `-v` to also delete the database).

## Deploy to Render
`render.yaml` is a Blueprint: it builds `backend/Dockerfile` and provisions a PostgreSQL database. Create a Blueprint Instance from this repository. Free Render web services sleep when idle, and free Render Postgres databases expire after 30 days, so use a paid plan for real data.
