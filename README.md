# TypeRace — Multiplayer Typing Arena

A real-time multiplayer typing competition platform built with Spring Boot 3.4.5, Spring WebSocket/STOMP (with SockJS), Spring Security, Spring Data JPA, H2 persistent storage, `TaskScheduler`, and Thymeleaf/vanilla JavaScript.

---

## Original Problem Statement

**PS03 — TypeRace: Multiplayer Typing Arena**

Build a real-time multiplayer typing platform where up to eight players compete on the same passage with synchronized countdowns, live standings, and server-calculated typing scores.

---

## Features

- **Authentication & Role-Based Access Control**
  - Registered racers (`RACER`) with BCrypt-hashed passwords and session-based authentication.
  - Instant `GUEST` sessions with server-generated unique identities.
  - Protected `ADMIN` accounts for moderation, passage management, and platform oversight.
  - Server-derived `Principal` identity for all REST and WebSocket actions (no trusted client-sent usernames) and CSRF protection.
- **Room Management & Matchmaking**
  - Public rooms and private invitation-only rooms with 6-character codes.
  - Public matchmaking (`POST /api/rooms/matchmaking`) that matches players by `PassageMode` or creates a new public room when none are available; private rooms are excluded.
  - Concurrency-safe joining enforcing a strict 8-player maximum capacity and duplicate-membership prevention.
  - Minimum 2 players required before starting a multiplayer race, ready-status tracking, host controls, and clean leave/host-transfer handling.
- **Synchronized Race Lifecycle**
  - Lifecycle: `WAITING -> COUNTDOWN -> RUNNING -> COMPLETED` (plus `TIMED_OUT` and `CANCELLED`).
  - Passage text remains hidden until the server emits `RACE_STARTED` at the end of the configurable 10-second countdown.
  - Configurable 120-second race duration with automatic server-enforced timeout, cleanup of scheduled tasks, and `/api/races/{id}/state` resynchronization for reconnecting clients.
- **Server-Authoritative Typing Reconstruction & Scoring**
  - Bounded input batches (max 128 characters) supporting normal typing, **backspace**, and **corrections**.
  - Strict sequence-number validation (duplicate, out-of-order, missing-batch detection) and offset/length checks with server resync acknowledgements on `/user/queue/acks`.
  - Server-computed WPM, accuracy, progress percentage, and completion detection (client `finished` flags cannot finalize a race early).
  - **Accuracy & Correction Rule:** Every inserted character counts toward `totalChars` (`correctChars` or `incorrectChars`). Backspacing and retyping updates the reconstructed text (improving current correct characters for WPM and allowing clean completion), while historical mistake attempts remain in `totalChars` so accuracy reflects all keystrokes made.
- **Real-Time Standings & Disconnection Handling**
  - Periodic and event-driven `/topic/races/{id}` `STANDINGS_UPDATE` broadcasts with deterministic ranking (completed by completion time; active by progress, accuracy, and WPM; disconnected/unfinished clearly marked).
  - `SessionDisconnectEvent` / `SessionSubscribeEvent` tracking with a configurable 15-second reconnection grace period. Disconnection alone is never flagged as cheating.
- **Anti-Cheating & Admin Review**
  - Configurable detection for oversized batches, impossible WPM, sudden input bursts, high character/message rates, invalid offsets, sequence tampering, premature completion, out-of-window input, and unauthorized access.
  - Persistent `SuspiciousInputFlag` records with admin `APPROVE` / `REJECT` workflow that reconciles `RaceResult.verified`.
- **Passages, Profiles & Time-Window Leaderboards**
  - 8 seeded passage modes: `GENERAL`, `EASY`, `MEDIUM`, `HARD`, `TECHNICAL`, `PROGRAMMING`, `QUOTES`, `PRACTICE`.
  - UTC-bounded leaderboards (`daily`, `weekly`, `monthly`, `all`) with mode filtering and pagination, excluding flagged, disconnected, and unfinished results.
  - Racer profiles with verified/flagged/unfinished breakdown, race history, and WPM/accuracy trend charts.

---

## Technology Stack

- **Java 17** (tested on JDK 24 targeting release 17)
- **Spring Boot 3.4.5** (Web, Security, WebSocket/STOMP, Data JPA, Validation, Thymeleaf)
- **SockJS & STOMP.js**
- **H2 Database** (file-backed `./data/typingrace` for local persistence; in-memory for tests)
- **Maven** & **JUnit 5 / Mockito / Spring Boot Test**

---

## System Architecture

```
Browser Clients (SockJS + STOMP + Fetch/CSRF)
   │
   ├── HTTP/REST (Spring Security Session + BCrypt + XSRF-TOKEN)
   │     ├── /api/auth/**          -> AuthController / AuthService
   │     ├── /api/rooms/**         -> RoomController / RoomService (Pessimistic + per-room locks)
   │     ├── /api/races/**         -> RaceController / RaceService
   │     ├── /api/leaderboards/**  -> LeaderboardController
   │     ├── /api/profiles/**      -> ProfileController / ProfileService
   │     ├── /api/passages/**      -> PassageController / PassageService
   │     └── /api/admin/**         -> AdminController / AdminService
   │
   └── WebSocket /ws (SockJS + HttpSessionHandshakeInterceptor + WebSocketAuthChannelInterceptor)
         ├── Inbound /app/races/{id}/input -> RaceWebSocketController -> RaceService
         ├── Lifecycle Events              -> WebSocketEventListener + WebSocketSessionRegistry
         └── Broker Destinations:
               ├── /topic/rooms/{code}     (ROOM_UPDATE, COUNTDOWN, RACE_STARTED, RACE_FINISHED)
               ├── /topic/races/{id}       (STANDINGS_UPDATE, RACE_RESULT, DISCONNECT/RECONNECT, RACE_FINISHED)
               └── /user/queue/acks|errors (Private batch ACKs, resync state, error alerts)
```

---

## Database Schema

Core and supporting JPA entities (persisted in H2 `./data/typingrace`):

- **`racer`**: `id`, `username` (unique), `display_name`, `password_hash` (BCrypt, `@JsonIgnore`), `role` (`RACER`/`GUEST`/`ADMIN`), `guest`, `enabled`, `created_at`.
- **`passage`**: `id`, `title`, `text` (up to 4000 chars), `mode`, `difficulty`, `length`, `active`, `created_at`, `updated_at`.
- **`room`**: `id`, `code` (unique), `host_username`, `invite_only`, `status`, `passage_id` (FK), `max_players`, `created_at`, `version`.
- **`room_participant`**: `id`, `room_id` (FK), `racer_id` (FK), `username`, `display_name`, `host`, `ready`, `connected`, `joined_at`, `last_seen_at`; unique constraint `(room_id, username)`.
- **`race`**: `id`, `room_code`, `passage_id`, `passage_title`, `passage_mode`, `passage_text`, `starts_at`, `ends_at`, `completed_at`, `status`, `created_at`.
- **`race_result`**: `id`, `race_id`, `username`, `display_name`, `passage_mode`, `total_chars`, `correct_chars`, `incorrect_chars`, `final_typed_length`, `progress_percent`, `wpm`, `accuracy`, `position`, `completion_time_ms`, `completed`, `unfinished`, `flagged`, `disconnected`, `verified`, `review_status`, `submitted_at`; unique constraint `(race_id, username)`.
- **`suspicious_input_flag`**: `id`, `race_id`, `room_code`, `username`, `category`, `reason`, `metadata`, `severity`, `review_status`, `reviewed_by`, `reviewed_at`, `review_note`, `created_at`.

---

## Project Directory Structure

```
src/
├── main/
│   ├── java/com/team/student/
│   │   ├── StudentApplication.java
│   │   ├── authentication/
│   │   │   ├── AuthController.java
│   │   │   ├── AuthService.java
│   │   │   ├── AuthUserResponse.java
│   │   │   ├── GuestSessionRequest.java
│   │   │   ├── LoginRequest.java
│   │   │   ├── RacerPrincipal.java
│   │   │   ├── RacerUserDetails.java
│   │   │   ├── RacerUserDetailsService.java
│   │   │   ├── RegisterRequest.java
│   │   │   └── SecurityConfig.java
│   │   ├── backend/
│   │   │   ├── AdminController.java / AdminService.java
│   │   │   ├── GlobalExceptionHandler.java
│   │   │   ├── LeaderboardController.java
│   │   │   ├── PassageController.java / PassageService.java
│   │   │   ├── ProfileController.java / ProfileService.java
│   │   │   ├── RaceController.java / RaceService.java / RaceWebSocketController.java
│   │   │   ├── RoomController.java / RoomService.java
│   │   │   ├── TypingRaceProperties.java
│   │   │   ├── WebSocketAuthChannelInterceptor.java
│   │   │   ├── WebSocketConfig.java
│   │   │   ├── WebSocketEventListener.java
│   │   │   ├── WebSocketSessionRegistry.java
│   │   │   └── DTOs (CreateRoomRequest, JoinRoomRequest, MatchmakingRequest, ReadyRequest,
│   │   │             InputBatchMessage, InputAckResponse, ParticipantDto, RoomResponse,
│   │   │             RaceStateResponse, StandingEntry)
│   │   ├── database/
│   │   │   ├── Entities (Racer, Passage, Room, RoomParticipant, Race, RaceResult, SuspiciousInputFlag)
│   │   │   ├── Enums (Role, PassageMode, DifficultyLevel, RoomStatus, RaceStatus, FlagReviewStatus)
│   │   │   └── Repositories (*Repository.java)
│   │   └── frontend/
│   │       └── HomeController.java
│   └── resources/
│       ├── application.properties
│       ├── static/css/style.css
│       ├── static/js/app.js
│       └── templates/index.html
└── test/
    ├── java/com/team/student/
    │   ├── StudentApplicationTests.java
    │   ├── AuthAndSecurityIntegrationTest.java
    │   ├── RoomManagementIntegrationTest.java
    │   ├── RaceEngineUnitAndServiceTest.java
    │   ├── LeaderboardProfileAdminIntegrationTest.java
    │   └── WebSocketMultiplayerIntegrationTest.java
    └── resources/application-test.properties
```

---

## Authentication & Role Permissions

| Role | Capabilities |
| --- | --- |
| **GUEST** | Server-generated guest identity (`POST /api/auth/guest`), create/join rooms, matchmaking, live races, public leaderboards, own session profile |
| **RACER** | Register (`POST /api/auth/register`), login/logout, all GUEST capabilities + persistent race history & performance trend analytics |
| **ADMIN** | All RACER capabilities + user enable/disable, passage create/edit/activate/deactivate, suspicious flag review (`APPROVE`/`REJECT`), platform overview |

**Seeded Local Admin Credentials (for demo/testing):**
- Username: `admin`
- Password: `Admin@12345` *(configurable in `application.properties` via `typerace.admin.*`)*

---

## REST API Documentation

### Authentication (`/api/auth`)
- `POST /api/auth/register` — Register a new `RACER` account and start session.
- `POST /api/auth/login` — Authenticate `RACER` or `ADMIN`.
- `POST /api/auth/guest` — Create an authenticated `GUEST` session.
- `POST /api/auth/logout` — End current session.
- `GET /api/auth/me` — Get current authenticated user info.
- `GET /api/auth/csrf` — Retrieve CSRF token (`X-XSRF-TOKEN` / `XSRF-TOKEN` cookie).

### Rooms & Races (`/api/rooms`, `/api/races`)
- `POST /api/rooms` — Create a public or private room (`inviteOnly`, `mode`).
- `POST /api/rooms/{code}/join` — Join room by invitation code (max 8 players).
- `POST /api/rooms/matchmaking` — Find an open public room for `mode` or create one.
- `GET /api/rooms/public` — List open public `WAITING` rooms (optional `?mode=`).
- `GET /api/rooms/{code}` — Get room state and participants (passage text never included before start).
- `POST /api/rooms/{code}/ready` — Toggle player ready state (`{ "ready": true }`).
- `POST /api/rooms/{code}/start` — Host starts synchronized countdown (requires >= 2 players).
- `POST /api/rooms/{code}/leave` — Leave room (handles host transfer or in-race exit).
- `GET /api/races/{raceId}/state` — Authorized race state & reconstruction snapshot for reconnecting participants.
- `GET /api/races/{raceId}/standings` — Current/final race standings.

### Leaderboards, Profiles & Passages
- `GET /api/leaderboards?window=weekly&mode=GENERAL&page=0&size=20` — UTC time-window (`daily`, `weekly`, `monthly`, `all`), optional `mode`, paginated verified scores.
- `GET /api/profiles/me` & `GET /api/profiles/{username}` — Performance stats, recent history, and chronological WPM/accuracy trend data.
- `GET /api/passages` — Active passage metadata (titles, modes, difficulties, lengths).

### Admin (`/api/admin`, requires `ROLE_ADMIN`)
- `GET /api/admin/overview` — Platform statistics.
- `GET /api/admin/racers` & `PATCH /api/admin/racers/{id}/status` — List and enable/disable racers.
- `GET /api/admin/rooms` & `GET /api/admin/races` — Inspect rooms and race results.
- `GET /api/admin/flags` & `POST /api/admin/flags/{id}/review` — Filter and `APPROVE`/`REJECT` suspicious flags.
- `GET/POST/PUT/PATCH/DELETE /api/admin/passages` — Manage typing passages.

---

## WebSocket / STOMP Event Documentation

- **Endpoint:** `/ws` (SockJS enabled; authenticated HTTP session required; origin patterns configured via `typerace.websocket.allowed-origin-patterns`).
- **Client Send:**
  - `/app/races/{raceId}/input` — `InputBatchMessage`: `{ batchStartOffset, deleteCount, text, clientSequence, finished }`.
- **Subscriptions (authorized per room/race participant):**
  - `/topic/rooms/{code}` — `ROOM_UPDATE`, `COUNTDOWN`, `COUNTDOWN_CANCELLED`, `RACE_STARTED` (reveals passage text), `RACE_FINISHED`.
  - `/topic/races/{raceId}` — `STANDINGS_UPDATE`, `RACE_RESULT`, `PLAYER_DISCONNECTED`, `PLAYER_RECONNECTED`, `RACE_FINISHED`.
  - `/user/queue/acks` — Private `InputAckResponse` (server-computed WPM/accuracy/progress + `resyncRequired` recovery).
  - `/user/queue/errors` — Private error / suspicious-flag notifications.

---

## Anti-Cheating Implementation

Thresholds are configurable in `application.properties` (`typerace.anticheat.*`):
- `max-batch-size=128`: rejects oversized batches (`OVERSIZED_BATCH`).
- `max-wpm-threshold=220.0` & `min-completion-ms=1500`: flags impossible speeds (`IMPOSSIBLE_SPEED`).
- `max-burst-chars=45` within `burst-window-ms=250` & `max-chars-per-second=30.0`: flags sudden bursts (`INPUT_BURST`, `HIGH_SUBMISSION_RATE`).
- `max-messages-per-second=35`: per-player sliding-window rate limiter (`RATE_LIMIT`).
- Sequence/offset/lifecycle guards: `INVALID_OFFSET`, `DUPLICATE_SEQUENCE`, `OUT_OF_ORDER_SEQUENCE`, `BEFORE_START`, `AFTER_COMPLETION`, `PREMATURE_COMPLETION`, `UNAUTHORIZED_PARTICIPANT`.
- Flagged results are excluded from verified leaderboards until reviewed and approved by an `ADMIN`.

---

## Setup, Build, Test & Run

**Requirements:** Java 17+ and Maven 3.9+.

```bash
# Build and run the full unit & integration test suite
mvn clean verify

# Start the application on http://localhost:8080
mvn spring-boot:run
```

---

## Two-Client Demonstration Steps

1. Open **Browser Window A** at `http://localhost:8080` and click **Start Guest Session** (or register/login).
2. Open **Browser Window B** (Incognito/Private or second browser) at `http://localhost:8080` and start a second guest/racer session.
3. In Window A, create a public or private room and copy the 6-character invitation code.
4. In Window B, enter the invitation code (or select the room in Open Matchmaking Rooms) and click **Join Room**.
5. Verify both players appear in the 8-slot lobby. Confirm the passage remains hidden.
6. Both players click **Mark Ready** (or Host clicks **Start Race**) to trigger the synchronized 10-second countdown.
7. When the countdown reaches `GO`, verify both windows reveal the exact same passage simultaneously.
8. Type in both windows (including using **Backspace** to correct a character) and observe real-time character highlighting and live progress bars / WPM standings.
9. Complete the race on both clients to inspect final server-calculated rankings, WPM, accuracy, and mistakes.
10. Open **Leaderboards** (test Daily/Weekly/Monthly/All-Time and Mode filters) and **Profile** (inspect stats, history, and WPM/Accuracy trend charts).
11. Sign in as `admin` / `Admin@12345` to inspect the **Admin** dashboard (platform stats, passages, racers, and suspicious flag review).

---

## Known Limitations

- The frontend uses CDN-hosted `sockjs-client` and `@stomp/stompjs` scripts (`cdn.jsdelivr.net`), requiring internet access on the client browser to load those two JS libraries.
- In-memory active race session state is single-node; horizontal scaling across multiple backend instances would require an external STOMP broker (e.g., RabbitMQ/Redis) and shared session state.
