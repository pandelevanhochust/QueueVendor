# Favori Foto queue app

A queue management app for a photo studio. Staff manage rooms and 10-minute rounds, create guest QR links, and record guest ratings and feedback. Managers edit rooms, manage staff accounts and review stored records.

- `frontend/` – Next.js + Ant Design frontend (staff, manager and guest views); see [frontend/README.md](frontend/README.md)
- `backend/` – Spring Boot 3 / Java 17 API (see [backend/README.md](backend/README.md))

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
