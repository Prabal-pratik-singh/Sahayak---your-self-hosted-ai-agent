==================================================================
SAHAYAK - SYSTEM DESIGN NOTES (for interviews and revision)
==================================================================

THE ONE-LINE PITCH
------------------
"Sahayak is a self-hosted, multi-user AI agent built as a MODULAR
MONOLITH: a React frontend, a Spring Boot backend, and PostgreSQL —
three Docker containers. The AI picks from ~20 real tools (email,
LinkedIn, GitHub, Google Calendar, scheduling, web, memory, files)
and every tool is locked to the logged-in user at the code level."


==================================================================
1. ARCHITECTURE STYLE: MODULAR MONOLITH — NOT MICROSERVICES
==================================================================

What it is: ONE backend application (a single Spring Boot process),
but internally organized into clean, independent packages — auth,
agent, tasks, attachments, integrations/linkedin, integrations/github,
activity, and so on. Each package owns its own controllers, services,
and entities.

WHY NOT MICROSERVICES (the answer interviewers want):

- Microservices solve ORGANIZATIONAL problems — hundreds of developers
  stepping on each other, teams needing independent deploys. Sahayak
  has one developer. Splitting it into 10 services would add network
  calls, distributed failures, service discovery, and 10 deploy
  pipelines while solving a problem I don't have.

- A monolith is not the same as a mess. The package-per-feature layout
  means the LinkedIn module doesn't know the GitHub module exists. If
  it ever NEEDED to become microservices, the seams are already cut —
  you'd lift a package out, not untangle spaghetti.

- Operational cost: self-hosted users run this with ONE command
  (docker compose up). That's a feature. Nobody self-hosts a
  12-service mesh.

DEPLOYMENT SHAPE — classic 3-tier client-server:

    Browser (React SPA)
          |  HTTPS
          v
    [frontend container]  nginx — serves the built React app,
          |               and proxies /api/* to the backend
          v
    [backend container]   Spring Boot (Java 21) — all business logic
          |  JDBC
          v
    [postgres container]  PostgreSQL — the single source of truth

nginx doing the proxying means the browser talks to ONE origin (no
CORS pain in production) and the backend is never directly exposed.


==================================================================
2. DATABASE: POSTGRESQL — ONE DATABASE FOR EVERYTHING, ON PURPOSE
==================================================================

What lives in it: users & login tokens, conversations & full chat
history, scheduled tasks, connected accounts (encrypted), per-user AI
keys (encrypted), uploaded files (as binary "bytea"), notes/memory,
activity log.

WHY POSTGRES, AND WHY ONLY ONE DATABASE:

1. The data is relational. Users own conversations, tasks, connections,
   files — classic foreign-key relationships with strict ownership.
   A relational DB enforces this naturally (e.g., a UNIQUE constraint
   guarantees one LinkedIn connection per user).

2. ACID transactions matter here. Example: the task scheduler claims a
   task with a single atomic UPDATE ... WHERE status='PENDING' — even
   if two server instances ran, a task can never execute twice. That
   guarantee is free with Postgres; with a NoSQL store I'd have to
   build it myself.

3. Fewer moving parts beats "right tool for each job" at this scale.
   Files COULD live in S3, chat memory COULD live in Redis, jobs COULD
   live in RabbitMQ. Each adds a service to install, secure, back up.
   One Postgres = one backup, one connection string, and everything
   survives a restart together. (Postgres also has pgvector for future
   document search, so even RAG won't force a second store.)

4. Files in bytea — the interview-worthy trade-off: uploads are capped
   at 15 MB, and a scheduled LinkedIn post might need its image DAYS
   LATER, even if the chat that uploaded it was deleted. Keeping bytes
   in the DB makes them durable, transactional, and backed up with
   everything else. I'd move to object storage only when files get big
   or many — and I can say precisely when that switch happens.

Schema management: Hibernate ddl-auto: update evolves the schema on
boot — pragmatic for a solo project (new columns get a SQL default so
old rows survive); in a bigger team I'd switch to Flyway migrations.


==================================================================
3. THE HEART: HOW ONE CHAT MESSAGE FLOWS (THE DATA FLOW)
==================================================================

Tell this story slowly in an interview:

1. User types "Post this image on LinkedIn tomorrow 9 AM" + attaches
   a photo.

2. React uploads the photo FIRST  ->  POST /api/attachments (multipart)
   - server re-validates size/type, checks magic bytes (is it REALLY
     a PNG?), stores bytes in Postgres, returns id #42

3. React sends the message  ->  POST /api/chat/stream  (SSE)
   body:   { message, conversationId, provider, attachmentIds: [42] }
   header: Authorization: Bearer <login token>

4. Backend resolves WHICH AI answers (ProviderAccessService):
   - user's own API key for that engine?  -> use it (BYOK)
   - else server's key?                   -> use it
   - engine can't see images?             -> auto-route to one that can

5. Backend builds the request:
   - system prompt built FRESH every time: current date-time, which
     apps this user connected, their saved notes
   - the message + the image as real multimodal input
   - ~20 TOOLS, each created NEW for this request and bound to THIS
     user's id — hard isolation, not a polite prompt instruction
   - conversation memory loaded from Postgres by key "u<user>:c<chat>"

6. The model decides: future action -> calls the scheduleTask tool
   with a SELF-CONTAINED instruction: "Post image attachment id #42 to
   LinkedIn with caption '...'" + runAt timestamp -> row in Postgres.

7. The reply streams back token-by-token as Server-Sent Events; the
   UI shows "Thinking..." until the first token arrives.

8. Next morning 9 AM: TaskRunner (polls every 30s) claims the task
   with an atomic UPDATE, replays the instruction through the same
   agent AS THAT USER, the LinkedIn tool fetches image #42 from
   Postgres, runs LinkedIn's 3-step image upload, posts, and records
   it in the activity feed.
   If the AI provider is out of quota at that moment -> the task goes
   back to PENDING, +30 minutes, and retries for up to a day.
   A temporary failure never kills a task.

WHY SSE (SERVER-SENT EVENTS) AND NOT WEBSOCKETS?
Streaming a reply is one-directional — server to browser. SSE is plain
HTTP: it passes through nginx and proxies without special handling,
reconnects natively, and needs no connection-state management.
WebSockets would buy nothing here and cost complexity.
(Real lesson learned: nginx buffers responses by default, which turned
the "stream" into one big chunk — fixed with proxy_buffering off.)

WHY A POLLING SCHEDULER INSTEAD OF A MESSAGE QUEUE?
The tasks table IS the queue. TaskRunner polls every 30 seconds — for
human-scale reminders that latency is invisible, tasks survive
restarts because they're database rows, and the atomic-claim UPDATE
gives exactly-once execution. Kafka/RabbitMQ here would be
resume-driven engineering.


==================================================================
4. SECURITY MODEL (say this proudly)
==================================================================

- AUTH: email + BCrypt-hashed passwords; opaque random login tokens
  checked by a filter on every request; everything under /api requires
  auth except health, login/register, and OAuth callbacks. The API is
  STATELESS — no server sessions.

- ISOLATION IS STRUCTURAL, NOT VERBAL. Every tool instance is
  constructed per-request with the caller's userId baked in, and every
  repository query is owner-scoped (findByIdAndUserId). The model
  literally CANNOT touch another user's data — even a prompt-injected
  "email me Bob's data" has no tool that can reach Bob.

- SECRETS: all third-party credentials (SMTP passwords, OAuth tokens,
  users' AI keys) are AES-ENCRYPTED AT REST with a server secret; the
  real .env is gitignored. API responses never include credentials.

- UPLOADS: client checks are UX only; the server re-validates size,
  extension, and MAGIC BYTES (a .png that's really an .exe gets
  rejected), and sanitizes filenames against path tricks.

- OAUTH (LinkedIn/GitHub/Google/Composio): standard authorize->callback
  flow with random single-use "state" tokens (10-minute lifetime)
  against CSRF; rate limiting per user on chat and uploads.


==================================================================
5. DESIGN DECISIONS INTERVIEWERS WILL DIG INTO
==================================================================

8 AI ENGINES BEHIND ONE INTERFACE
One factory (ChatClientFactory) knows every engine; most speak the
OpenAI protocol so they reuse one client pointed at different URLs.
Each engine has capability flags — toolCapable, visionCapable — and
the app DEGRADES HONESTLY: chat-only engines never receive tool
definitions; text-only engines never receive images (those messages
auto-route to a vision engine, with a visible note).

BYOK (BRING YOUR OWN KEY)
Per-user encrypted keys; a user's key wins over the server's key.
Provider health is tracked per key-scope, so one user's exhausted
quota doesn't show as an outage for everyone. This is what makes a
free public instance affordable.

SELF-HEALING OVER HARDCODING (three real examples)
- LinkedIn sunsets its API versions -> the code tries a list of
  candidate versions and remembers the one that works.
- Free Llama models sometimes fumble tool-call syntax (Groq error
  "tool_use_failed") -> detected and retried once, invisibly.
- Provider quota dead when a scheduled task fires -> the task is
  postponed 30 minutes and retried for up to a day, never insta-failed.

DIRECT APIs FIRST, MIDDLEMAN ONLY WHEN FORCED
LinkedIn/GitHub/Google Calendar are direct OAuth — credentials stay on
the server. Gmail's direct route requires Google's paid verification,
so there's an OPT-IN Composio path, with the privacy trade-off stated
plainly in the UI. A hybrid, honestly labeled.

SERVER-SIDE DOCUMENT/IMAGE HANDLING
PDFs/docs are parsed by Apache Tika ON THE SERVER and the extracted
text is inlined into the prompt (size-capped, truncation marked) — the
model is never asked to "open a file" it can't open. Images travel as
real multimodal input, never as fake file paths.


==================================================================
6. "HOW WOULD YOU SCALE IT?" (the follow-up they WILL ask)
==================================================================

Current honest limits: the rate limiter and OAuth state maps are
IN-MEMORY, so the design assumes a single backend instance.

The scaling path, in order:

1. MORE USERS: the API is stateless (token auth, all state in
   Postgres) -> run 2+ backend containers behind a load balancer;
   move rate-limiting/state maps to Redis; the task runner already
   survives multiple instances thanks to atomic claims.

2. MORE DATA: move file bytes from bytea to object storage (S3/MinIO),
   keeping metadata in Postgres; add read replicas for heavy reads.

3. MORE LOAD ON SLOW WORK: split TaskRunner into its own worker
   process — the FIRST "microservice", extracted along a seam that
   already exists.

The strong closing line: "It's a monolith today because that's correct
today — and here is the exact order in which I'd break it apart."
That beats "I used microservices" in any interview.


==================================================================
CHEAT-SHEET (memorize these)
==================================================================

STACK:    React 18 + Vite | nginx | Spring Boot 3.5 + Spring AI |
          Java 21 | PostgreSQL 16 | Docker Compose

STYLE:    modular monolith, 3-tier, stateless REST + SSE streaming

NUMBERS:  8 AI engines, ~20 tools, 7 integrations (Email/SMTP,
          LinkedIn, GitHub, Google Calendar, Telegram, Discord, Slack,
          + optional Composio-Gmail)

SECURITY: BCrypt, opaque tokens, AES-encrypted credentials,
          per-request tool isolation, magic-byte upload validation,
          OAuth state tokens, per-user rate limits

RELIABILITY: DB-backed scheduler with atomic claims, transient-failure
          retry (quota -> postpone not fail), self-healing LinkedIn
          API versioning, tool-flake auto-retry
