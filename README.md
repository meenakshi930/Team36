# TypeRace — Multiplayer Typing Arena

A real-time multiplayer typing race platform built with Spring Boot and WebSocket/STOMP. TypeRace brings up to eight players together to compete on the same passage, with live standings and server-calculated typing scores.

## Project Overview

TypeRace provides public matchmaking and private invitation rooms for competitive typing races. The platform is designed around server-authoritative race timing, synchronized countdowns, bounded typing input batches, and fair-play validation.

## Features

- Racer registration, login and guest access
- Role-based access for Racer, Guest and Admin
- Public matchmaking and private invitation rooms
- Multiplayer races for up to eight players
- Synchronized countdown and passage reveal at race start
- Server-side typing reconstruction from bounded input batches
- Live race progress, WPM, accuracy and standings
- Suspicious input detection and administrative review
- Disconnection handling and unfinished race timeouts
- Passage modes, racer profile trends and time-window leaderboards

## Technology Stack

| Layer | Technology |
| --- | --- |
| Backend | Java, Spring Boot 3.4.5 |
| Real-time communication | Spring WebSocket, STOMP |
| Security | Spring Security |
| Persistence | Spring Data JPA |
| Validation | Bean Validation |
| Scheduling | Spring TaskScheduler |
| Frontend | HTML, CSS, JavaScript |
| Build tool | Maven |
| Testing | Unit, service and multiplayer integration tests |
| Version control | Git and GitHub |

## System Architecture

```mermaid
flowchart TD
    A[Browser clients] -->|HTTP REST| B[Spring Boot controllers]
    A <-->|WebSocket / STOMP| C[Race WebSocket controller]
    B --> D[Authentication and room services]
    B --> E[Race service]
    C --> E
    E --> F[Race timing and input validation]
    E --> G[Live standings and results]
    G -->|STOMP updates| A
    D --> H[JPA persistence]
    E --> H
    H --> I[(Database)]
```

## Race Workflow

1. A player signs in, registers or starts a guest session.
2. The player creates or joins a room through matchmaking or an invitation code.
3. The server coordinates the countdown and reveals the passage when the race starts.
4. Clients send bounded typing input batches to the server.
5. The server reconstructs typing progress, calculates scores and broadcasts live standings.
6. The race ends on completion or timeout, and results are made available for review and leaderboards.

## Data Model

| Entity | Purpose |
| --- | --- |
| Racer | Player identity and profile |
| Passage | Typing passage content and modes |
| Room | Multiplayer room and membership |
| Race | Race session and lifecycle |
| RaceResult | Typing scores and race outcomes |

## API and Event Routes

Core routes from the project specification:

| Method / protocol | Route | Purpose |
| --- | --- | --- |
| POST | `/api/rooms` | Create a room |
| POST | `/api/rooms/{code}/join` | Join a room |
| STOMP SEND | `/app/races/{id}/input` | Submit typing input batches |
| GET | `/api/leaderboards` | Retrieve leaderboard data |

## Getting Started

### Prerequisites

- JDK compatible with the version declared in `pom.xml`
- Apache Maven
- Git
- A modern web browser
- Database configuration as required by the application's configuration files

### Clone the repository

```bash
git clone https://github.com/meenakshi930/Team36.git
cd Team36
git switch main
```

### Build and test

```bash
mvn clean verify
```

### Run the application

```bash
mvn spring-boot:run
```

Open [http://localhost:8080](http://localhost:8080) in your browser.

Alternatively, after a successful build:

```bash
java -jar target/typing-race-0.0.1-SNAPSHOT.jar
```

Keep the server running while using the application. Configure any required database settings locally; do not commit passwords or secrets.

## Multiplayer Demo

1. Open the application in a normal browser window and an incognito window.
2. Start separate guest sessions or sign in using different accounts.
3. Create a private room in the first window and join using its invitation code in the second.
4. Start the race and observe the countdown, passage reveal and live standings.
5. Complete the race and inspect the results and leaderboard.
6. Use a controlled test to submit an invalid input burst and check the validation response.
7. Verify disconnect and timeout handling.

## Team Contributions

| Member | Responsibility | Branch |
| --- | --- | --- |
| Member 1 | Authentication, security and room management | `feature/auth-room` |
| Member 2 | Real-time multiplayer race engine and WebSocket integration | `feature/race-engine` |
| Member 3 | Database, persistence and analytics | `Prince_Database_3` |
| Member 4 | Frontend and project integration | `Rinku-feature/frontend-integration` |

All four branches have been merged into `main` through pull requests.

## Project Status

- [x] Four feature branches merged
- [x] Maven build successful
- [x] Executable Spring Boot JAR generated
- [x] Application started on port 8080
- [x] Frontend loaded in browser
- [ ] Final end-to-end multiplayer demo and requirement verification

The feature list describes the intended project scope. Full runtime behavior, including anti-cheat validation and leaderboard correctness, should be confirmed through the final demo.

## Repository

[Team36 — TypeRace](https://github.com/meenakshi930/Team36)

Developed as a collaborative Spring Boot academic project by Team 36.
