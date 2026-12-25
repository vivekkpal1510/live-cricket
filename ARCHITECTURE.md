# Live Cricket architecture

One simulator advances a shared T20 match. Every browser sees the same sequence of deliveries, even when it reconnects to a different WebSocket server. **MongoDB owns the match state.** Redis helps the servers send updates quickly, and Gemini runs outside the scoring transaction.

[Run locally](README.md#run-locally) · [HTTP API](contracts/openapi.json) · [Event schemas](contracts/events.schema.json) · [Printable diagram](docs/system-architecture.pdf)

## System diagram

The diagram shows the [two-hub Compose configuration](compose.bonus.yaml). Each browser opens one socket. Nginx sends all API requests to the primary backend and routes each socket to either hub.

```mermaid
flowchart TB
    Fan["React browser"] <-->|"HTTP and WebSocket"| Edge["Nginx · static files and proxy"]
    subgraph Primary["Primary Spring Boot process"]
        API["REST API and authentication"]
        Engine["Simulator and match engine"]
        AI["Commentary, summaries, Ask and moderation"]
        HubA["Primary WebSocket hub"]
        Relay["Event publisher"]
        API -->|"Predictions and admin actions"| Engine
        API -->|"Ask and chat"| AI
        Engine -->|"After commit"| Relay
        AI -->|"Saved updates"| Relay
    end
    Edge -->|"/api/"| API
    Edge <-->|"/ws"| HubA
    Edge <-->|"/ws"| HubB["Second Spring Boot process · relay hub"]
    Engine -->|"Scoring transaction"| DB[("MongoDB · replica set")]
    API -->|"Accounts and queries"| DB
    AI <-->|"Facts, jobs and quota"| DB
    AI <-->|"Bounded model calls"| Model["Gemini via chat completions"]
    Relay -->|"1. Store event"| DB
    Relay -->|"2. Publish"| Redis["Redis Pub/Sub"]
    Redis --> HubA
    Redis --> HubB
    DB -->|"Replay and recovery"| HubA
    DB -->|"Replay and recovery"| HubB
```

The [base configuration](compose.yaml) runs one backend with local queues. It omits Redis and the second hub. The [HTTPS overlay](compose.https.yaml) adds TLS at Nginx. Neither option changes who owns match writes.

## From delivery to screen

1. **Decide the outcome.** The simulator or an admin action calls [MatchEngine.advance](backend/src/main/java/app/cricket/match/MatchEngine.java). [Scoring](backend/src/main/java/app/cricket/match/Scoring.java) applies the outcome to the previous state. A wide adds a run and advances the delivery sequence while the legal-ball count stays unchanged.
2. **Commit together.** One MongoDB transaction inserts the ball, updates the over and match snapshot, settles a closed over and queues a summary when the innings changes. Commentary starts pending. A failed transaction produces no live ball.
3. **Distribute the result.** In two-hub mode, [RedisRelay](backend/src/main/java/app/cricket/realtime/RedisRelay.java) appends an event to MongoDB and publishes it on `cricket:demo:events`. Both hubs subscribe, including the primary. Each hub sends frames only to its own fans.
4. **Recover gaps.** A browser reconnects with `/ws?matchId=demo&since=120` if 120 was its last delivery. [LiveHub](backend/src/main/java/app/cricket/realtime/LiveHub.java) registers it before reading the latest committed sequence. If that sequence is 125, it replays 121–125 in order while buffering new frames. It skips overlapping deliveries and fills gaps before resuming live delivery.
5. **Attach commentary.** A worker saves the line against the ball and publishes a separate event with `ballSeq`. The [client](frontend/src/live.ts) can associate delayed text with the correct delivery while newer balls arrive.

## MongoDB data model

Three identifiers serve different purposes. The match ID stays `demo`. The game ID changes when a new T20 begins. The delivery sequence continues across games, so a reconnect cursor remains meaningful at the boundary. An **over key** below means the combination of `matchId`, `gameId`, `innings` and `over`.

| Collection | Identity or relationship | Stored data and use |
|---|---|---|
| `users` | Account ID, unique normalized email | Display name, password hash, role and creation time. Predictions and chat refer to the account ID. |
| `matches` | One current document per match ID | Embedded team rosters, active players, game, innings, totals, target, legal balls, over progress and last sequence. |
| `balls` | Unique `(matchId, seq)`, indexed by over key | Delivery time, players, outcome, extras, running totals and commentary status, text and source. Supports replay and statistics. |
| `overs` | Unique over key | Total runs including extras, closure and settlement status. One over contains many deliveries. |
| `predictions` | Unique over key plus user ID | Selected run range, submission time, status and points. A fan can make one pick per over. |
| `chat` | Message ID, match ID and user ID | Approved text, display name and creation time. The room spans games on the same match. |
| `inningsSummaries` | ID built from match, game and innings | Final sequence, team, retry state, three highlights and their source. |
| `commentaryBank` | Versioned document `v1` | Last valid batch, retry count and earliest refresh time. A failed refresh can retry twice before a 24-hour pause, even across restarts. |
| `providerUsage` | Shared document `shared` | Attempt timestamps and summary and moderation flags. Older entries without a moderation flag count toward the non-chat limit until they expire. |
| `moderationDecisions` | Normalized message digest | Explicit decisions with check and expiry timestamps. A TTL index removes expired records. |
| `hubEvents` | Relay event ID, 24-hour expiry index | Short-term recovery log for balls, commentary, summaries and chat. Its cursor is separate from the browser's ball sequence. |
| `socketMetrics` | One document per hub, `Primary` or `Relay` | Latest aggregate sample, refreshed every five seconds for the admin dashboard. |

### Prediction consistency

[Prediction submission](backend/src/main/java/app/cricket/prediction/Predictions.java) and delivery advancement share a lock on the primary match engine. The server checks the requested window while holding the lock. The first delivery closes that window, including a wide or no-ball. The unique index rejects duplicate submissions even if two requests arrive together.

Settlement updates only pending picks. It scores a partial final over and voids picks for overs that never start. On startup the writer revisits closed overs still marked pending. The leaderboard sums scored predictions for the current game across both innings, breaking ties by user ID. This avoids maintaining a second points balance.

## AI and trust boundaries

Nginx serves the browser and proxies requests. Spring validates bearer tokens and enforces fan and admin permissions. Provider credentials stay on the server. The hub profile handles socket traffic and health checks, with no second simulator.

| Feature | Model responsibility | Server responsibility when capacity is limited |
|---|---|---|
| Commentary | In quota mode, select one approved phrase for each of nine outcomes in one batch. | Validate all nine selections, insert player names and reuse the batch for 24 hours. Keep the last valid batch or use scorecard text if refresh fails. |
| Ask | Interpret open-ended questions using public scoring facts and return evidence keys. | Compute common statistics and win estimates locally. Validate evidence keys and supply factual values. Eligible analysis questions can fall back to live facts. |
| Innings recap | Choose wording for three computed highlights. | Validate each choice. On quota exhaustion, persist the verified scorecard wording. |
| Chat | Return an explicit allow or block decision. | Apply high-confidence local blocks first, reuse a 24-hour MongoDB decision cache, rate-limit submissions and withhold messages when approval is unavailable. |

[ProviderBudget](backend/src/main/java/app/cricket/ai/ProviderBudget.java) persists reservations before outbound attempts, including failures. The additional Ask limiter and provider cooldown are in memory. The [README](README.md#ai-and-quota-limits) lists the settings. These controls cover this installation. Other applications sharing a provider project can consume its allowance.

Chat checks a SHA-256 digest of normalized text after applying rate limits and local blocks. Unknown decisions and invalid timestamps require fresh moderation. If that fails, the API withholds the message and returns HTTP 503. The shared quota reserves five daily attempts and one per minute for chat by default. A provider-wide cooldown can still prevent new decisions.

## Trade-offs and failure modes

| Decision | Benefit | Cost or failure mode |
|---|---|---|
| Single writer, two socket hubs | One ordering point for deliveries and prediction locks. More fans can receive the same event. | Losing the writer stops simulation and writes. Adding writers would require shared coordination for match ownership, relay IDs and provider budgets. |
| MongoDB transaction plus current snapshot | Fast score reads and consistent settlement with each delivery. | Each ball writes several documents. The demo uses a single replica-set member, so a database outage stops play. |
| Redis Pub/Sub plus a short MongoDB event log | Fast delivery with recovery from missed Redis notifications. | Hubs query MongoDB on gaps and idle polls. The relay insert occurs after the scoring transaction. A crash in between can lose a notification. Ball replay can repair scores, while other views may need a history refresh. |
| One bounded queue per connection | A slow browser cannot indefinitely hold up other fans. | A full 64-item queue disconnects that fan, which must reconnect and replay. |
| Reusable model-selected commentary | Provider usage stays independent of ball and viewer counts in quota mode. | Wording can repeat. The model does not write a new sentence for every ball. |
| Shared request ceiling | Background activity has a bounded cost across restarts. | Heavy use can still exhaust the shared allowance and temporarily prevent chat posting. |

## Verification

- [Acceptance](tests/acceptance.sh) and [settlement](tests/settlement.sh) exercise persistence, authorization, races and repeat-safe scoring.
- [Two-hub checks](tests/bonus.sh) exercise a Redis outage, cross-hub replay, summary recovery and quota exhaustion.
- [HTTPS checks](tests/https.sh) compare 50 clients over 100 balls with REST history. See the [measured results](README.md#mumbai-performance) for the environments and timing uncertainty.
