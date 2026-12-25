# Live Cricket · Krikbuzz

Watch a simulated Goa vs Delhi T20, predict the next over and follow the same delivery across devices. The match runs continuously, including when everyone disconnects.

[Watch live in Mumbai](https://35.207.217.56/) · [Architecture, data model and trade-offs](ARCHITECTURE.md) · [System diagram](docs/system-architecture.pdf) · [API](contracts/openapi.json) · [WebSocket events](contracts/events.schema.json)

## Try a match

1. Open Live on two devices. The field animates the current delivery. Tap the score header to inspect earlier balls. The trajectory illustrates the outcome, without measured shot coordinates.
2. Create a fan account. Predict a range before the first delivery of the selected over. Even a wide closes the window. An exact range earns 10 points, an adjacent range earns 3 and the opposite range earns 0. Check the leaderboard after settlement.
3. Try “Who is the best bowler so far?” and “Who is likely to win?” in Ask. The estimate changes as the chase progresses. Compare the answer with the scorecard and trends.
4. Open Chat on both devices. Approved messages appear live. After an innings, expand the three highlights. Voice playback depends on the browser's installed voices.

## Run locally

Install Docker with Compose v2 or newer and OpenSSL. From a fresh clone, create local credentials once. The subshell refuses to overwrite an existing `.env`.

```sh
(
  set -euC
  umask 077
  sed -e "s/^JWT_SECRET=.*/JWT_SECRET=$(openssl rand -hex 48)/" \
      -e 's/^ADMIN_EMAIL=.*/ADMIN_EMAIL=admin@example.test/' \
      -e "s/^ADMIN_PASSWORD=.*/ADMIN_PASSWORD=$(openssl rand -hex 20)/" \
      .env.example > .env
)
```

To use Gemini, edit the three provider fields in the private `.env`. Use an available chat-compatible model from your project. Leave all three blank for offline scorecard commentary and common match questions. Posting chat and provider analysis require credentials. Never put the API key in frontend code.

```dotenv
LLM_BASE_URL=https://generativelanguage.googleapis.com/v1beta/openai
LLM_API_KEY=
LLM_MODEL=gemini-3.1-flash-lite
LLM_SAVE_QUOTA=true
```

```sh
docker compose -f compose.yaml -f compose.bonus.yaml up -d --build --wait
curl -fsS http://localhost:3000/api/health
```

Open [localhost:3000](http://localhost:3000). The local admin uses the email and generated password in your private file. Stop with `docker compose -f compose.yaml -f compose.bonus.yaml down` to retain MongoDB data. Keep the same Compose project name on restart.

## How delivery works

```mermaid
flowchart LR
  Fans[React clients] --> N[Nginx]
  N -->|REST and WebSocket| A[Spring Boot API and simulator]
  N -->|WebSocket| H[Second hub]
  A -->|Durable state and events| M[(MongoDB replica set)]
  A -->|Committed events| R[Redis Pub/Sub]
  R --> H
  R --> A
  H -->|Replay by sequence| M
  A -->|Bounded requests| G[Gemini]
```

A single Java 21 process owns the simulator and all writes. MongoDB stores accounts, deliveries, predictions, chat, summaries and scores. Redis distributes events to the two WebSocket hubs. A reconnecting browser supplies its last sequence number so either hub can recover gaps from MongoDB. Adding a hub increases fan capacity. The writer and database remain single points of failure in this demo.

## AI and quota limits

Check [your project's limits](https://aistudio.google.com/rate-limit) before choosing budgets. The defaults are application safeguards. Other clients using the same Google project can still exhaust its [shared quota](https://ai.google.dev/gemini-api/docs/rate-limits).

| Setting in quota mode | Default | Scope |
|---|---:|---|
| LLM_RPM | 4 | All provider attempts in a rolling minute |
| LLM_DAILY_LIMIT | 20 | All attempts in 24 hours, including failures |
| MODERATION_DAILY_RESERVE | 5 | Part of the shared limit protected for uncached chat messages |
| SUMMARY_DAILY_LIMIT | 4 | Subset available for innings highlights |
| ASK_RPM / ASK_DAILY_LIMIT | 2 / 12 | Further limits for external questions per running backend |

- **Commentary.** In quota mode Gemini selects nine outcome-specific lines in one batch. The server validates each choice and inserts player names, adding the score and overs on wickets, fours and sixes. This reuses model-selected wording across deliveries. After success the next refresh is due in 24 hours. A failure keeps the last valid set or scorecard text. Retries wait at least one minute and then five minutes. A third failure pauses refreshes for 24 hours. Provider cooldowns and shared budgets can extend these waits.
- **Ask.** Common statistics and the 2,000-simulation win estimate run locally. Open-ended questions send a compact match snapshot. The server validates evidence keys, supplies numbers and can return live facts when analysis is unavailable.
- **Moderation.** Chat posts require an explicit allow decision. An outage or exhausted budget can temporarily prevent posting. Messages are never sent unmoderated.
- **Moderation resilience.** Local checks reject clear threats and attempts to override moderation. Only explicit `ALLOW` or `BLOCK` decisions with valid timestamps are reusable for up to 24 hours. Invalid or expired entries require a fresh decision. With default limits, Ask, summaries and commentary together can use up to 15 of 20 daily attempts and three of four per minute. Chat can use any remaining capacity. A positive reserve protects one slot per minute when RPM exceeds one. Set the reserve to zero to share all slots. If the reserve reaches the daily limit, only moderation can call the provider.
- **Highlights.** The server computes three facts and validates the selected wording. Quota exhaustion uses verified scorecard lines. Summaries are saved per innings and replayed to reconnecting fans.
- **Persistence.** Shared usage and commentary refresh state survive backend restarts in MongoDB. Provider HTTP 429 pauses requests across features. Keep quota mode enabled on a free plan. Disabling it requests a model selection for every ball and bypasses these application budgets.

## Verification

Use Java 21, Node 22, Docker, OpenSSL and Chrome. Run from the repository root. Each integration script creates a separate Compose project and cleans up its test volumes and containers. Browser tests write screenshots under `docs/screenshots`.

```sh
(cd backend && ./mvnw -B verify)
(cd frontend && npm ci && npm test -- --run && npm run build)
(cd tests && npm ci && npm run contract)
./tests/acceptance.sh
./tests/settlement.sh
./tests/chat.sh
./tests/ai.sh
./tests/browser.sh
./tests/bonus.sh
TEST_REPORT=/tmp/cricket-single.json ./tests/https.sh
TEST_REPORT=/tmp/cricket-dual.json ./tests/https.sh --bonus
```

The integration suites use a test provider or disable external calls. They cover access control, persistence, prediction races, settlement retries, moderation, provider failures, replay, Redis outages, mobile layouts and HTTPS. The two HTTPS profiles also check 50 concurrent clients over 100 deliveries.

## Mumbai performance

Each December 23, 2026 run used 50 connections for 100 consecutive balls. All 5,000 delivery and 5,000 commentary observations in each run matched REST. Times are in milliseconds. Open the run links for raw samples.

| Run (UTC) | Median | p95 | p99 | Maximum | Clock uncertainty |
|---|---:|---:|---:|---:|---:|
| [Mumbai 05:57 · 46b51d1](docs/mumbai-46b51d1.json) | 68.75 | 162.75 | 273.75 | 548.75 | ±28.75 |
| [Mumbai 10:21 · existing deployment](docs/mumbai-20261223T102147Z.json) | 50.25 | 80.25 | 134.25 | 164.25 | ±26.75 |
| [Local 10:21 · two hubs, mock AI](docs/dual-hub-20261223T102135Z.json) | 23 | 40 | 46 | 53 | ±4 |

The client measures receipt against the ball timestamp and estimates clock offset before and after each run. Network conditions vary. A [separate Mumbai reconnect test](docs/mumbai-replay-20261223T102446Z.json) recovered five missed deliveries for each of five fans in 60–203 ms.

The public runs predate the new commentary cache. During the second Mumbai check the app returned a best-bowler ranking, a win estimate, an unsupported-question refusal and two innings summaries. An approved chat message arrived over WebSocket. A momentum question returned the live-facts fallback. In a separate [local Gemini run with 50 clients](docs/quota-50-20261223T102503Z.json), one batch covered all 1,500 delivery observations across 30 balls. With one more request, the same question returned analysis and supporting facts, then the next question used the fallback after the configured test budget was exhausted.

To repeat a read-only run against a server you operate, use the command below. It checks ordered ball and commentary events against history and writes the timing samples. It takes about five minutes.

```sh
BASE_URL=https://35.207.217.56 node tests/realtime.mjs --clients 50 --balls 100 --commentary --output /tmp/mumbai.json
```
