# Framora backend (Spring Boot 3.3, Java 17+)

Implements SRS v1.0 FR-1..FR-27: editor auth, projects, video versions + FFmpeg previews, review links, timestamp comments with drawings,
WebSocket chat, change requests, immutable approval, payment (Mock/Razorpay), delivery, dashboard, notes, notifications, admin.

> **Not compiled here.** Maven Central was unreachable from the build sandbox, so this code was never built or tested.
> Run `mvn clean verify` first and fix any small compile errors. `src/test` has a few unit tests (also never run).

## Run (dev, no setup)
    FRAMORA_DEV_MODE=true SPRING_PROFILES_ACTIVE=h2 mvn spring-boot:run
H2 in memory, local-disk storage, mock payments, ffmpeg off (`FFMPEG_ENABLED=true` if ffmpeg is installed). Swagger at `/swagger-ui.html` (dev only).

## Run (real)
`docker compose up` starts PostgreSQL. Without dev mode the app refuses to start unless you set: `JWT_SECRET` (long random), a real payment
gateway + secrets, and ffmpeg enabled. See `.env.example`.

## Auth
Editors: `Authorization: Bearer <jwt>` (register/login). Clients: review link token via `X-Review-Token`. `<video>`/`<img>` tags cannot send
headers, so GET media paths also accept `?mediaToken=` (editor, 6h) or `?reviewToken=` (client).

## WebSocket
STOMP at `/ws`. Subscribe to `/topic/projects/{id}` (editor + client) or `/topic/projects/{id}/editor` (editor only). Clients cannot SEND.

## Rules worth knowing
Status flow DRAFT -> IN_REVIEW -> APPROVED -> PAID -> DELIVERED. New version/change request after approval returns to IN_REVIEW.
PAID/DELIVERED block uploads, comments, change requests. Price locks once approved/paid. Approvals are immutable. Payment is confirmed only
by signed checkout result or signed webhook.

## Known limitations
STOMP access is checked at CONNECT/SUBSCRIBE only; a media token stays valid up to 6h after logout; webhook does not check currency;
deleting a project deletes files immediately; no password reset / email verification.
