# Sahayak — The Complete Guide

**Everything about this project, explained from zero.**

> **Who is this for?**
> Someone who has never seen this codebase. Maybe never seen Spring Boot or React either.
> Every technical word is explained the first time it appears, with a real-world comparison.
> If you read this top to bottom, you will understand the whole system — how it works, why every
> technology was chosen, and where every important line of logic lives.

**Version documented:** backend `0.4.0`, frontend `0.4.0`
**Written from:** the actual source code (117 Java files + 29 React files), not from the older README.
Where the code and the old docs disagree, **this document follows the code** and says so.

---

## Table of contents

| # | Part | What you learn |
|---|---|---|
| 1 | [What is Sahayak?](#part-1--what-is-sahayak) | The idea, in plain words |
| 2 | [The big picture](#part-2--the-big-picture-architecture) | The 3 boxes the whole system is made of |
| 3 | [Technology stack — what and WHY](#part-3--the-technology-stack--what-and-why) | Every tool used, and the reason |
| 4 | [The database](#part-4--the-database--every-table-explained) | All 13 tables, explained |
| 5 | [Life of a chat message](#part-5--life-of-a-chat-message-the-master-flow) | The single most important flow |
| 6 | [The AI engine layer](#part-6--the-ai-engine-layer-the-clever-part) | 10 engines, routing, failover, BYOK |
| 7 | [Tools — the agent's hands](#part-7--tools--the-agents-hands) | All 25 tools |
| 8 | [The scheduler](#part-8--the-scheduler-doing-things-later) | How "post it tomorrow at 6 PM" works |
| 9 | [Security](#part-9--security-layer-by-layer) | 8 layers of defence |
| 10 | [Integrations & OAuth](#part-10--integrations--how-connecting-apps-works) | Email, LinkedIn, GitHub, Calendar… |
| 11 | [Files, documents, images](#part-11--files-documents-and-images) | Upload, read PDFs, generate pictures |
| 12 | [Voice](#part-12--voice-talking-and-listening) | Speech in, speech out |
| 13 | [Cost control](#part-13--cost-control-how-a-free-server-survives) | Daily caps and BYOK |
| 14 | [The frontend](#part-14--the-frontend-react) | How the React app is built |
| 15 | [Deployment & DevOps](#part-15--deployment--devops) | Docker, nginx, HTTPS, backups |
| 16 | [Tests](#part-16--tests) | What is tested and why |
| 17 | [Design decisions](#part-17--design-decisions--the-interview-questions) | The trade-offs, defended |
| 18 | [Known limits](#part-18--known-limits-honest-list) | Where it would break |
| 19 | [Glossary](#part-19--glossary-every-jargon-word) | Every jargon word, defined |
| 20 | [How to extend it](#part-20--how-to-extend-it) | Adding your own feature |
| A | [Complete API reference](#appendix-a--complete-api-reference) | Every endpoint |
| B | [Where to find things](#appendix-b--where-to-find-things-file-map) | File map — "I want to understand X" |
| — | [One-page summary](#final-summary--the-one-page-version) | The whole thing, memorised |

> **Reading routes.** In a hurry? Parts **1 → 2 → 5** give you the whole system in 20 minutes.
> Preparing for an interview? Add Parts **6, 8, 9, 17**. Coming to change the code?
> Start with **Appendix B**.

---

# Part 1 — What is Sahayak?

## The one-sentence version

> Sahayak is a **self-hosted AI assistant** that doesn't just talk — it **does things**:
> sends email from your mailbox, posts on your LinkedIn, creates calendar events, opens GitHub
> issues, and can do all of that **later**, at a time you choose.

"Sahayak" (सहायक) is Hindi for **helper / assistant**.

## The analogy: a personal assistant vs. an encyclopedia

Think about the difference between two kinds of help:

| | An encyclopedia | A personal assistant |
|---|---|---|
| "What's the capital of France?" | ✅ Tells you: Paris | ✅ Tells you: Paris |
| "What's the weather right now?" | ❌ Prints a 1998 climate table | ✅ Looks it up live |
| "Email this to my boss" | ❌ Can't | ✅ Sends it |
| "Post this tomorrow at 6 PM" | ❌ Can't | ✅ Writes it in the diary, does it tomorrow |
| "Remember I prefer short replies" | ❌ Can't | ✅ Remembers forever |

**ChatGPT out of the box is closer to the encyclopedia.** It's brilliant at talking, but it can't
reach into *your* Gmail or *your* LinkedIn.

**Sahayak is the assistant.** The AI model is its brain, but Sahayak gives that brain **hands**
(tools it can use), **a memory** (a database), and **a diary** (a scheduler).

## "Self-hosted" — what that means

*Self-hosted* = **you run it on your own computer or your own rented server.** Nobody else owns it.

| | Normal SaaS (ChatGPT, Notion…) | Self-hosted (Sahayak) |
|---|---|---|
| Where does it run? | The company's servers | Your machine / your VPS |
| Who sees your data? | The company | You |
| Who pays? | You, monthly | You pay only for the server (or ₹0 on a laptop) |
| Can you change it? | No | Yes — it's your code |

**Analogy:** SaaS is renting an apartment. Self-hosted is owning a house. More responsibility
(you fix the plumbing), total control.

## "Multi-user" — the important twist

Sahayak isn't a single-person toy. One running server can serve **many people**, and each person:

- has their **own login**
- connects their **own** Gmail, LinkedIn, GitHub, Calendar
- has their **own** conversations, notes and scheduled tasks
- can plug in their **own** AI key

And critically: **user A can never see or touch user B's anything.** Not because the AI is politely
asked to behave — but because of how the code is physically built (explained in [Part 9](#part-9--security-layer-by-layer)).

## What it can actually do — the full list

| Ability | Example you'd type | What happens under the hood |
|---|---|---|
| 💬 Chat | "Explain recursion" | Normal AI answer, streamed word by word |
| 🌦️ Live weather | "Weather in Delhi?" | Calls the Open-Meteo API |
| 🔍 Web search | "Who won yesterday's match?" | Calls Tavily / Brave / DuckDuckGo |
| 📖 Wikipedia | "Who was Ramanujan?" | Calls Wikipedia's API |
| 🔗 Read a page | "Summarise https://…" | Fetches the page, strips HTML, reads it |
| 🧠 Remember | "Remember I'm vegetarian" | Saves a note, used in every future chat |
| ⏰ Schedule | "Remind me at 6 PM" | Writes a row in the database; a runner fires it |
| ✉️ Send email | "Email Ravi the report" | Uses *your* SMTP account |
| 💼 Post on LinkedIn | "Post this on LinkedIn" | Uses *your* LinkedIn OAuth token |
| 📅 Calendar | "Dentist tomorrow 5 PM" | Creates a real Google Calendar event |
| 🐙 GitHub | "Open an issue in my repo" | Creates a real GitHub issue |
| ✈️ Telegram / Discord / Slack | "Message the team" | Your bot / your webhook |
| 🖼️ See images | *(attach a photo)* "What's this?" | Real image input to a vision model |
| 📄 Read documents | *(attach a PDF)* "Summarise this" | Apache Tika extracts the text server-side |
| 🎨 Create images | "Make a Diwali poster saying 'Happy Diwali'" | Generates the picture, stamps exact text on it |
| 🎙️ Voice | *(press mic and talk)* | Speech → text → agent → text → speech |

---

# Part 2 — The big picture (architecture)

## The three boxes

Almost every web application in the world is three boxes. Sahayak is no exception.

```
   ┌──────────────────────────────────────────────────────┐
   │                      YOUR BROWSER                    │
   │            (Chrome, Edge, Safari on a phone)         │
   └────────────────────────┬─────────────────────────────┘
                            │  HTTPS
                            ▼
   ┌──────────────────────────────────────────────────────┐
   │  BOX 1 — FRONTEND container        (nginx + React)   │
   │  • Serves the app's HTML/CSS/JS                      │
   │  • Forwards anything starting with /api to Box 2     │
   │  Port 5173                                           │
   └────────────────────────┬─────────────────────────────┘
                            │  HTTP (inside Docker's private network)
                            ▼
   ┌──────────────────────────────────────────────────────┐
   │  BOX 2 — BACKEND container         (Spring Boot)     │
   │  • ALL the thinking: auth, AI routing, tools,        │
   │    scheduling, encryption, integrations              │
   │  Port 8080 (localhost only)                          │
   └───────┬──────────────────────────────┬───────────────┘
           │ JDBC                         │ HTTPS
           ▼                              ▼
   ┌────────────────────┐    ┌────────────────────────────┐
   │ BOX 3 — POSTGRES   │    │  THE OUTSIDE WORLD         │
   │ The single source  │    │  Claude, Gemini, Groq…     │
   │ of truth. Every    │    │  Gmail SMTP, LinkedIn,     │
   │ byte lives here.   │    │  GitHub, Google Calendar,  │
   │ Port 5432 (local)  │    │  Wikipedia, Open-Meteo…    │
   └────────────────────┘    └────────────────────────────┘

   ┌────────────────────────────────────────────┐
   │  BOX 4 (OPTIONAL) — OLLAMA container       │
   │  A small AI model running on YOUR machine. │
   │  Free, offline, handles small talk.        │
   │  Port 11434 (local). Delete it and         │
   │  everything still works.                   │
   └────────────────────────────────────────────┘
```

**This shape has a name: 3-tier client–server architecture.**
- **Tier 1 (presentation):** the browser + the React app — what you see
- **Tier 2 (application/logic):** Spring Boot — what thinks
- **Tier 3 (data):** PostgreSQL — what remembers

**Analogy — a restaurant:**
- **Frontend** = the dining room and the waiter. Pretty, takes your order, brings food.
- **Backend** = the kitchen. Does all the real work. You never go in.
- **Database** = the pantry/fridge. Where everything is stored between orders.
- **The outside world** = suppliers the kitchen phones (the AI providers, Gmail, LinkedIn).

## Why nginx sits in front (a subtle but important detail)

Look again: the browser talks **only** to the frontend container. It never talks to the backend
directly. nginx (inside the frontend container) *forwards* `/api/...` requests to the backend.

This buys three things:

1. **One address for everything.** The browser sees a single website. No CORS headaches in
   production. (*CORS = a browser security rule that blocks a page on site A from calling site B.
   By making everything look like site A, the rule never triggers.*)
2. **The backend is never exposed to the internet.** In `docker-compose.yml` the backend binds to
   `127.0.0.1:8080` — meaning "only this machine can reach me." Same for Postgres.
3. **One thing to put HTTPS on.** You point Caddy (a web server that gets TLS certificates
   automatically) at port 5173 and you're done.

`frontend/nginx.conf` — the forwarding rule, with two hard-won fixes in it:

```nginx
location /api/ {
    proxy_pass http://backend:8080;
    client_max_body_size 80m;   # nginx defaults to 1 MB → any real photo got rejected (413)
    proxy_buffering off;        # without this, "streaming" replies arrive in one big lump
}
```

> 💡 **That `proxy_buffering off;` line is a genuine war story.** nginx normally collects a whole
> response before passing it on (buffering). That's usually good. But Sahayak streams the AI's reply
> word-by-word — buffering turned a live typewriter effect into a 20-second pause followed by a wall
> of text. One line fixed it.

## "Modular monolith" — the architectural style

There are two famous ways to organise a backend:

| | **Monolith** | **Microservices** |
|---|---|---|
| What it is | One program | Many small programs talking over a network |
| Deploy | One command | One pipeline per service |
| Debug | One log file, one stack trace | Correlate logs across 10 services |
| Good for | Small teams, clear scope | Hundreds of developers, independent teams |
| Cost | One container | Service mesh, discovery, monitoring… |

**Sahayak is a monolith — deliberately.** But it's a **modular** monolith: inside the one program,
the code is split into clean, self-contained folders (called *packages* in Java), one per feature:

```
com.sahayak/
├── agent/           ← the AI brain: routing, prompts, chat endpoint
├── auth/            ← accounts, login, tokens, security rules
├── conversations/   ← chat threads: titles, pinning, history, search
├── tasks/           ← the scheduler: entity, runner, tools
├── notes/           ← long-term memory
├── keys/            ← users' own AI keys (BYOK)
├── usage/           ← daily message allowance
├── monitoring/      ← engine health + error classification
├── attachments/     ← uploaded files
├── images/          ← image generation + text overlay
├── voice/           ← speech-to-text
├── web/             ← weather, Wikipedia, search, page fetch
├── activity/        ← "what Sahayak did" feed
├── admin/           ← the owner's dashboard
├── contact/         ← public contact form
├── common/          ← shared: crypto, errors, rate limit, app secret
└── integrations/
    ├── email/       ← SMTP
    ├── linkedin/    ← LinkedIn OAuth + posting
    ├── github/      ← GitHub OAuth + issues/repos/commits
    ├── google/      ← Google Calendar OAuth + events
    ├── messaging/   ← Telegram bot + Discord/Slack webhooks
    └── composio/    ← optional one-click Gmail middleman
```

**Analogy:** A monolith isn't the same as a mess. Think of a well-organised house — one building,
but the kitchen, bedroom and bathroom are separate rooms with walls. A *mess* would be one giant
room with a bed next to the stove. Microservices would be building the kitchen, bedroom and
bathroom as **separate houses** connected by roads — which is madness unless you have a very large
family.

**Why this is the right choice here:**

- Microservices solve an **organisational** problem (many teams stepping on each other), not a
  technical one. This project has one developer.
- Self-hosted users must be able to run it with **one command**. Nobody self-hosts a 12-service mesh.
- The seams are already cut. If `tasks/` ever needed to become its own service, you'd *lift the
  folder out*, not untangle spaghetti.

---

# Part 3 — The technology stack — what and WHY

Every choice below is listed with **what it is** (in plain words), **why it was chosen**, and
**what the alternative would have cost.**

## Backend

### Java 21

**What:** A programming language, ~30 years old, famous for running big, long-lived server systems.

**Why 21 specifically:** It's an **LTS** release — *Long Term Support*, meaning security updates
for years. You don't want your server on a version that stops getting patches.

Two Java 21 features this project actually leans on:

- **Records** — a one-line way to make a simple data holder.
  ```java
  public record AuthenticatedUser(Long id, String email, String name) { }
  ```
  In older Java that same class was ~40 lines of boilerplate. This codebase uses records
  *everywhere* for API request/response shapes.
- **Virtual threads** — turned on in `application.yml`:
  ```yaml
  spring:
    threads:
      virtual:
        enabled: true
  ```
  **Analogy:** Old Java threads are like hiring one full-time employee per customer — expensive, so
  you can only afford a few hundred. Virtual threads are like a waiter who serves other tables while
  your food cooks. Sahayak spends most of its time *waiting* (for the AI, for Gmail, for LinkedIn),
  so this is exactly the right tool: the server can handle far more simultaneous users on the same
  small machine.

### Spring Boot 3.5.7

**What:** The most popular Java framework for building web servers.

**Why:** Without a framework, writing a web server means hand-writing HTTP parsing, JSON conversion,
database connection pooling, security filters… thousands of lines before you write a single feature.

**Analogy:** Building a house. Spring Boot is a **kit home** — the foundation, plumbing and wiring
are pre-installed to a known-good standard. You decide the rooms.

The specific superpower is **Dependency Injection (DI)**. Compare:

```java
// WITHOUT dependency injection — you build everything yourself, everywhere
public class ChatController {
    ChatController() {
        var db = new DatabaseConnection("localhost", 5432, "agent", "secret");
        var repo = new UserRepository(db);
        var auth = new AuthService(repo, new BCryptEncoder(), ...);
        // ...30 more lines, repeated in every class that needs these
    }
}

// WITH dependency injection — you declare what you need; Spring hands it over
@RestController
public class ChatController {
    private final AgentService agentService;
    private final RateLimiter rateLimiter;

    public ChatController(AgentService agentService, RateLimiter rateLimiter) {
        this.agentService = agentService;   // Spring passed these in, already built
        this.rateLimiter = rateLimiter;
    }
}
```

**Analogy for DI:** Instead of every chef in the restaurant going to the farm to buy their own
tomatoes, there's a stockroom manager who hands each chef exactly what they asked for. One place
decides *how* things are made; everyone else just uses them.

### Spring AI 1.1.7

**What:** A library that gives one common Java interface for talking to many different AI providers.

**Why it matters enormously here:** Claude, ChatGPT and Gemini all have completely different
HTTP APIs. Without this library, supporting 10 engines means 10 hand-written HTTP clients that
break whenever a provider changes something.

```java
// The SAME two lines work for Claude, ChatGPT, Gemini, Groq, Mistral, Cohere…
chatClient.prompt().user("Hello").call().content();
```

Spring AI also handles the genuinely hard parts:
- **Tool calling** — turning a Java method into something the AI can decide to invoke
- **Chat memory** — storing conversation history (here: straight into Postgres)
- **Streaming** — receiving the reply token by token
- **Multimodal input** — sending real images, not filenames

### PostgreSQL 16

**What:** A relational database — data in tables with rows and columns, like very strict spreadsheets
that can reference each other.

**Why relational and not MongoDB / NoSQL:**

1. **The data genuinely is relational.** A user *owns* conversations, tasks, files, connections.
   That's the exact shape a relational database is built for. One line enforces a real business rule:
   ```java
   @Table(uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "type"}))
   // → "one LinkedIn connection per user" is now impossible to violate, ever
   ```
2. **ACID transactions.** *(ACID = Atomicity, Consistency, Isolation, Durability — the guarantee
   that an operation either fully happens or fully doesn't, and once confirmed it's permanent.)*
   The scheduler depends on this. More in [Part 8](#part-8--the-scheduler-doing-things-later).
3. **One database beats "the right tool for each job" at this size.** Files *could* go to S3, chat
   memory *could* go to Redis, jobs *could* go to RabbitMQ. Each of those is another service to
   install, secure, monitor and back up. One Postgres = **one backup command, one connection string,
   and everything survives a restart together.**

**Analogy:** You *could* keep your documents in a filing cabinet, your photos in an album, your keys
on a hook and your cash in a safe. Or, when you own a small amount of everything, one well-organised
cupboard. Sahayak chose the cupboard — and documents exactly when to switch.

### Why NOT a message queue (Kafka / RabbitMQ) for scheduling?

**The tasks table *is* the queue.** A background job checks it every 30 seconds.

| | Postgres table + polling | Kafka / RabbitMQ |
|---|---|---|
| Extra services to run | 0 | 1–3 (broker, ZooKeeper…) |
| Survives a restart | Yes (rows on disk) | Yes, if configured right |
| Exactly-once execution | Yes, via one atomic `UPDATE` | Needs careful design |
| Latency | Up to 30 s | Milliseconds |
| Right for "remind me at 6 PM"? | ✅ Perfectly | Massive overkill |

30 seconds of delay is **invisible** for human reminders. Adding Kafka here would be
résumé-driven engineering.

### Other backend libraries

| Library | What it does | Why it's here |
|---|---|---|
| **Spring Security** | Login, password hashing, request filtering | Never write your own auth — it *will* have holes |
| **Spring Data JPA / Hibernate** | Turns Java objects into SQL rows automatically | Removes ~80% of hand-written SQL |
| **Spring Validation** | `@NotBlank`, `@Email`, `@Size(max=8000)` on inputs | Rejects bad input at the door, not deep in the code |
| **Spring Mail (JavaMail)** | Speaks SMTP | Sends email through each user's own mailbox |
| **Apache Tika** | Extracts text from PDF, DOCX, CSV… | So the AI can "read" an attached document |
| **Jackson** | JSON ⇄ Java objects | Every API response |
| **BCrypt** | One-way password hashing | Industry standard; deliberately slow to resist cracking |

## Frontend

### React 18

**What:** A JavaScript library for building user interfaces out of reusable **components**.

**Why:** Without it, updating the screen means hand-writing "find this element, change this text,
add this class" for every change — which becomes unmaintainable fast.

**The core idea:** you describe *what the screen should look like for the current data*, and React
figures out the minimum changes to the actual page.

```jsx
// You write this:
{messages.map((m, i) => <Bubble key={i} message={m} />)}
// React works out: "a new message arrived → add exactly one bubble". You never touch the DOM.
```

**Analogy:** Old-school JavaScript is giving turn-by-turn driving directions ("left, then right,
then straight"). React is giving the destination and letting the satnav re-route.

### Vite 6

**What:** The build tool — it bundles all your files into something a browser can load fast.

**Why:** Instant startup in development (changes appear in well under a second), and it produces
small, split-up files for production. `frontend/dist/` shows the result: the app is split into
separate chunks so heavy screens only download when you open them.

Its dev-mode proxy is why local development is painless:
```js
server: { proxy: { '/api': 'http://localhost:8080' } }
// The React dev server (port 5173) forwards /api calls to the backend (8080),
// exactly like nginx does in production. Same code path in dev and prod.
```

### Other frontend libraries

| Library | Purpose |
|---|---|
| **react-router-dom 7** | URL routing — `/about`, `/services`, `/contact` are real pages |
| **react-markdown + remark-gfm** | Renders the AI's markdown (bold, lists, tables, code) safely |
| **three.js** | The 3D animated sphere on the dashboard. Loaded lazily (~250 KB) so it never slows first paint |

**Notably absent:** no Redux, no state-management library, no CSS framework (Tailwind/Bootstrap),
no component kit (MUI). Everything is hand-written React Context + plain CSS. For an app this size
that's less code, not more, and zero dependency risk.

## Infrastructure

| Tech | What | Why |
|---|---|---|
| **Docker** | Packages an app with everything it needs into an image | "Works on my machine" becomes "works everywhere" |
| **Docker Compose** | Runs several containers together from one file | `docker compose up` starts the whole system |
| **nginx** | Web server + reverse proxy | Serves static files fast; hides the backend |
| **Caddy** *(optional)* | Reverse proxy with **automatic HTTPS** | Gets and renews TLS certificates with zero effort |
| **Ollama** *(optional)* | Runs a small AI model locally | Free small talk, no API cost, works offline |

**Analogy for Docker:** Shipping containers. Before them, every cargo had to be loaded by hand in a
different way. Standardise the box and any crane, ship or truck can move it. Docker is that box for
software.

### The two-stage Dockerfile — a nice trick

```dockerfile
# Stage 1: a big image with the full Java compiler and Maven
FROM maven:3.9-eclipse-temurin-21 AS build
COPY pom.xml ./
RUN mvn -q -DskipTests dependency:go-offline   # ← downloads libraries as their OWN layer
COPY src ./src
RUN mvn -q -DskipTests package

# Stage 2: a small image with only the Java RUNTIME — the compiler is thrown away
FROM eclipse-temurin:21-jre
COPY --from=build /app/target/*.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
```

Two wins:
1. **Small final image.** The compiler (hundreds of MB) never ships to production.
2. **Fast rebuilds.** Dependencies are downloaded in a separate layer *before* the source is
   copied — so changing your code doesn't re-download every library.

**Analogy:** You need a big messy workshop to build furniture, but you only deliver the chair.

There's also a small, telling detail in that same file:
```dockerfile
RUN apt-get install -y fontconfig fonts-dejavu-core fonts-noto-core
```
Fonts — because the server draws text onto generated images (Part 11), and Noto covers Devanagari
so Hindi text renders correctly.

---

# Part 4 — The database — every table explained

Everything Sahayak knows lives in **one PostgreSQL database** called `agentdb`.

## How tables get created

Sahayak does **not** ship hand-written SQL migration files. Instead:

```yaml
# application.yml
spring.jpa.hibernate.ddl-auto: update
```

`ddl-auto: update` means: *"on startup, look at my Java classes and add any missing tables/columns."*

**Analogy:** Instead of writing renovation blueprints, you tell the builder "make the house match
this drawing" and they add whatever's missing.

- ✅ **Pro:** zero setup. `docker compose up` on an empty database just works.
- ⚠️ **Con:** it only *adds*. It never renames or deletes, and it can't do complex data migrations.
  For a bigger team, **Flyway** (versioned SQL migration files) would be the right upgrade — and the
  code says so honestly.

Two escape hatches exist for things Hibernate can't manage:

```java
// common/DatabaseFixes.java — runs once at startup, idempotent
jdbc.execute("ALTER TABLE spring_ai_chat_memory ALTER COLUMN conversation_id TYPE varchar(128)");
```
> 💡 **Another war story.** Spring AI creates its chat-history table with `conversation_id varchar(36)`.
> Sahayak's keys look like `u12:c4837…` and can exceed 36 characters — so **every single chat message
> failed to save**, with a confusing "already exists" error. This one line widens the column at
> startup, safely, every time.

And columns added later carry a SQL default so old rows survive:
```java
@Column(nullable = false, columnDefinition = "integer not null default 0")
private int retries;
```

## The 13 tables

```mermaid
erDiagram
    users ||--o{ auth_tokens : "has sessions"
    users ||--o{ password_reset_tokens : "may have"
    users ||--o{ conversations : "owns"
    users ||--o{ scheduled_tasks : "owns"
    users ||--o{ agent_notes : "owns"
    users ||--o{ connections : "owns"
    users ||--o{ user_ai_keys : "owns"
    users ||--o{ stored_files : "owns"
    users ||--o{ activity_events : "owns"
    users ||--o{ daily_usage : "counted by day"
    conversations ||--o{ spring_ai_chat_memory : "keyed by uN:cM"

    users {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar display_name
        boolean disabled
        timestamp last_seen_at
        timestamp created_at
    }
    scheduled_tasks {
        bigint id PK
        bigint user_id
        varchar instruction
        timestamp run_at
        varchar status
        varchar result
        int retries
        varchar provider
        timestamp started_at
    }
    connections {
        bigint id PK
        bigint user_id
        varchar type
        varchar display_name
        varchar encrypted_config
        timestamp expires_at
    }
```

### 1. `users` — accounts

| Column | Meaning |
|---|---|
| `id` | Auto-incrementing number. **User #1 is the admin** if `APP_ADMIN_EMAIL` isn't set |
| `email` | Unique, always stored lowercase |
| `password_hash` | **BCrypt hash — never the password itself** |
| `display_name` | What the AI calls you |
| `disabled` | The admin can block an abusive account |
| `last_seen_at` | Updated at most once a minute; powers "online now" |

> **What's a hash?** A one-way scramble. `"hunter2"` → `"$2a$10$N9qo8uLO..."`. You can check a
> guess against the hash, but you can't reverse it. **Analogy:** you can turn a cow into a burger,
> not a burger back into a cow. So even if the whole database leaks, nobody learns anyone's password.

### 2. `auth_tokens` — login sessions

When you log in, the server generates a **random 32-byte token**, gives you the raw value, and stores
only its **SHA-256 hash**.

```java
// auth/AuthService.java
byte[] bytes = new byte[32];
random.nextBytes(bytes);                                   // cryptographically random
String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
record.setTokenHash(hash(token));                          // ONLY the hash is stored
return token;                                              // the raw token goes to the browser once
```

Lifetime: **30 days**. A background job purges expired ones every 6 hours.

> **Why hash the token too?** Same reason as passwords. A leaked database gives an attacker a list
> of useless hashes, not a list of working logins.

### 3. `password_reset_tokens`
Same design, 1-hour lifetime, **one active token per user** (creating a new one deletes the old).
Using it also **logs the user out everywhere** (`tokenRepository.deleteByUserId`) — correct behaviour
after a password change.

### 4. `conversations` — the chat sidebar
Title, pinned flag, timestamps. **The messages themselves are not here** — see table 5.
Auto-titling is a nice touch: a new chat is called "New chat" until your first message, which
becomes the title (first line, cut at a word boundary, max 48 chars).

### 5. `spring_ai_chat_memory` — the actual messages
Created and managed by **Spring AI**, not by Sahayak's own entities. The link between the two is a
**key string**:

```java
static String memoryKey(Long userId, Long conversationId) {
    return "u" + userId + ":c" + conversationId;     // e.g. "u7:c134"
}
```

> 🔒 **This tiny method is a security boundary.** The user id is baked into the key. User 7 physically
> cannot construct a key that reads user 8's messages, because the server builds the key from the
> *authenticated* session, never from anything the browser sent.

Only the **last 30 messages** per conversation are replayed to the AI (`MessageWindowChatMemory`),
which caps cost and stops old conversations from overflowing the model's context window.

### 6. `scheduled_tasks` — the diary
The heart of "do it later". Full explanation in [Part 8](#part-8--the-scheduler-doing-things-later).

| Column | Meaning |
|---|---|
| `instruction` | A **complete, self-contained** order, e.g. *"Post on LinkedIn with this exact caption: …"* |
| `run_at` | When to fire |
| `status` | `PENDING` → `RUNNING` → `DONE` / `FAILED` / `CANCELLED` |
| `retries` | How many times a temporary failure postponed it (max 48) |
| `provider` | Which AI engine created it, so it runs on the same one |
| `started_at` | Used to detect tasks stuck in `RUNNING` |

### 7. `connections` — your linked apps
One row per (user, app). The credentials are **not** stored in readable columns:

```java
@Column(nullable = false, length = 8000)
private String encryptedConfig;    // an AES-encrypted JSON blob
```

Types: `EMAIL`, `LINKEDIN`, `TELEGRAM`, `DISCORD`, `SLACK`, `GITHUB`, `GOOGLE_CALENDAR`, `GMAIL_COMPOSIO`.

> ⚠️ **Real gotcha in this project:** because `type` is a Postgres `CHECK`-constrained enum column,
> adding a *new* type in Java requires manually altering the constraint in the database.
> A GitHub connection once failed for exactly this reason.

### 8. `user_ai_keys` — BYOK (bring your own key)
Your personal API key for an AI provider, **AES-encrypted**. Unique per (user, provider).

### 9. `agent_notes` — long-term memory
Short facts the AI remembers about you. Limit 100 per user via tools, 200 via the UI.
Unlike the 30-message chat window, these **never expire** and are injected into *every* conversation.

### 10. `stored_files` — uploads
Files are stored **as raw bytes inside Postgres** (`bytea`), not on disk or S3.

```java
// No @Lob: on Postgres a plain byte[] maps to bytea (inline),
// whereas @Lob would map to a large-object OID needing separate stream handling.
@Column(nullable = false)
private byte[] content;
```

**Why bytes in the database — the interview-worthy trade-off:**
- Uploads are capped at **15 MB**, so they're small.
- A LinkedIn post scheduled for **next Tuesday** must still find its image — even if the chat that
  uploaded it was deleted. `conversation_id` is deliberately a *soft* link, **not** a foreign key
  that would cascade-delete the bytes.
- One backup covers everything.
- ⚠️ The honest limit: this doesn't scale to large or numerous files. The migration path (S3/MinIO,
  metadata stays in Postgres) is known and documented.

### 11. `activity_events` — "what Sahayak actually did"
Every real action (email sent, LinkedIn posted, image generated) writes a row here. Feeds the
dashboard's activity feed. Crucially, **recording can never break the action**:

```java
try { repository.save(event); }
catch (Exception e) { log.warn(...); }   // swallowed on purpose
```

### 12. `daily_usage` — the free-tier allowance
One row per (user, day). Deliberately in the database, not memory:

> *"the server restarts every time it is updated, and an allowance that silently resets on each
> deploy is not an allowance."*

The increment is done in SQL, not read-modify-write:
```java
@Modifying
@Query("update DailyUsage u set u.used = u.used + 1 where u.userId = :userId and u.day = :day")
int increment(...);
```
> **Why?** If two messages arrive at the same instant, read-modify-write would have both read "5"
> and both write "6" — one free message every time. Letting the database do the addition makes that
> impossible. This is a **race condition**, and it's a classic.

### 13. `contact_messages` — the public contact form
Rate-limited to 5 per hour per IP address.

---

# Part 5 — Life of a chat message (the master flow)

This is the single most important section. Follow one message all the way through.

**The scenario:** you attach a photo and type
*"Post this on LinkedIn tomorrow at 9 AM with a nice caption."*

## The complete journey

```mermaid
sequenceDiagram
    autonumber
    participant U as You (browser)
    participant N as nginx
    participant C as ChatController
    participant A as AgentService
    participant P as ProviderAccessService
    participant AI as AI model (e.g. Gemini)
    participant DB as PostgreSQL
    participant T as TaskRunner
    participant LI as LinkedIn

    U->>N: POST /api/attachments (the photo)
    N->>C: forward
    C->>DB: validate size + magic bytes, store bytes → id #42
    DB-->>U: { id: 42, kind: "image" }

    U->>N: POST /api/chat/stream {message, conversationId, attachmentIds:[42]}
    N->>C: forward (+ Authorization: Bearer token)
    C->>C: rate limit check (30/min)
    C->>A: chatStream(user, ...)

    A->>DB: fetch attachment #42 (owner-scoped!)
    A->>P: which engine answers?
    P-->>A: Gemini (user's own key, healthy, fastest)
    A->>DB: charge 1 daily message (only if server key)

    A->>DB: load notes + connections + last 30 messages
    A->>AI: system prompt + your text + REAL image + 25 tool definitions

    AI-->>A: "I'll call scheduleTask(...)"
    A->>DB: INSERT scheduled_tasks (instruction + runAt)
    AI-->>U: reply streams back token by token (SSE)

    Note over T: ...next morning, 9:00 AM...
    T->>DB: atomic claim: PENDING → RUNNING
    T->>A: runScheduledTask(owner, task)
    A->>AI: "Execute this instruction now: ..."
    AI-->>A: calls postImageToLinkedIn([42], "caption")
    A->>DB: fetch image #42
    A->>LI: 3-step upload + publish
    LI-->>A: post URL
    A->>DB: task DONE + activity_events row
```

Now the same journey, step by step, with the actual code.

## Step 1 — Upload the photo first

The React app uploads attachments **before** sending the message.

```jsx
// views/ChatView.jsx — upload first, so a failed upload aborts before we
// show a bubble referencing a file that didn't store
refs = await Promise.all(staged.map((a) => uploadFile(a.file, conversation.id)))
```

The server re-checks everything the client checked, plus one thing the client can't:

```java
// attachments/AttachmentService.java — magic bytes
case "png" -> b[0]==0x89 && b[1]=='P' && b[2]=='N' && b[3]=='G';
case "jpg" -> b[0]==0xFF && b[1]==0xD8 && b[2]==0xFF;
```

> **What are magic bytes?** The first few bytes of a file that identify its real type, regardless of
> its name. Renaming `virus.exe` to `photo.png` fools the extension check — it does **not** fool this.
> **Analogy:** checking someone's face, not just the name on their badge.

The filename is also sanitised against path tricks (`../../etc/passwd` → `passwd`), and the MIME type
is **generated by the server**, never trusted from the client.

## Step 2 — The request arrives

```java
// agent/ChatController.java
public record ChatRequest(
        @Size(max = 8000) String message,
        @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._-]*") String conversationId,
        @Size(max = 20) @Pattern(regexp = "[a-z]*") String provider,
        Boolean voice,
        @Size(max = 5) List<Long> attachmentIds) { }
```

Every field is bounded and pattern-checked **before any logic runs**. That `@Pattern` on
`conversationId` means a hostile client can't smuggle in anything but letters, digits, dot, dash,
underscore.

Then, in order:
1. **Who are you?** `TokenAuthFilter` already read the `Authorization: Bearer …` header, looked up
   the token hash, and attached an `AuthenticatedUser` to the request. If it didn't, Spring Security
   returns `401` before the controller is even reached.
2. **Rate limit** — 30 messages per minute per user, in memory:
   ```java
   long minute = System.currentTimeMillis() / 60_000;   // which minute are we in?
   window.count().incrementAndGet() <= limitPerMinute;
   ```
3. **Content check** — blank text is allowed *only* if there are attachments.

## Step 3 — Choose the brain

`AgentService` asks `ProviderAccessService` a deceptively deep question: *who answers this?*
Full detail in [Part 6](#part-6--the-ai-engine-layer-the-clever-part). Summary:

- `provider: "auto"` → the smart router picks the cheapest capable lane
- otherwise → the named engine, **your own key first**, server key as fallback
- **if the message has images and the chosen engine is blind → auto-swap to one that can see**

```java
// AgentService.routeForImages
boolean hasImages = files.stream().anyMatch(f -> "image".equals(f.getKind()));
if (!hasImages) return chosen;
return access.visionFallback(userId, chosen).orElse(chosen);
```

## Step 4 — Charge the allowance (fairly)

```java
if (!usage.enabled() || !resolved.drawsOnServerPool() || usage.exempt(user.email())) {
    return false;   // free lane, own key, or the owner → never counted
}
```

`drawsOnServerPool()` is subtle and clever:
```java
public boolean drawsOnServerPool() {
    return !LOCAL_ID.equals(id) && healthScope != null && !healthScope.contains(":u");
}
```
Health scopes for a user's own key look like `"gemini:u4"`. So the presence of `":u"` *is* the proof
that this request spends the user's own quota, not the shared pool. Elegant.

> 🐛 **A real bug this design fixed:** originally, if your own key ran dry, the failover quietly
> switched you to the *server's* key — and because you'd been marked "own key", you were never
> counted. Anyone with an exhausted key became an unlimited drain on the shared pool. Now
> `chargeAllowance` is called **again** on every engine switch, with an `alreadyCharged` flag so one
> user message still costs at most one allowance.

## Step 5 — Build the request

Three things get assembled:

**(a) The system prompt — rebuilt fresh every single time.**

```java
Prompts.system(user, connectionService.promptSummary(user.id()),
               notesSummary(user.id()), automatedRun,
               resolved.toolCapable(), resolved.liteTools(), voice)
```

It contains:
- the **current date and time** (so "tomorrow" means something)
- **who the user is** (name + email)
- **which apps they've connected** — literally `"- LinkedIn posting: CONNECTED (posts as Prabal)."`
- **their saved notes**
- **what mode this is** — typed chat / hands-free voice / automated task run

> **Why rebuild it every time instead of caching?** Because all four of those things change.
> A cached prompt would tell the AI it's still Tuesday and that LinkedIn isn't connected.

**(b) The message text.** Images are attached as *real image data*. Documents are different —
Apache Tika extracts their text **on the server** and it's pasted into the message:

```java
text.append("\n\n--- Attached document \"").append(file.getFilename())
    .append("\" — its full text is ALREADY extracted below. ")
    .append("Do NOT call any tool to open, fetch or read this file; just use this text. ---\n")
```

> 💡 That "Do NOT call any tool to open this file" sentence is **load-bearing**. Without it, smaller
> models saw a filename and tried to "open" it with the web tool — which always failed. The comment
> in the code says exactly that.

**(c) The tools** — up to 25 Java methods the AI may choose to call. Every user-scoped one is
constructed **new, for this request, with the user's id baked in**:

```java
tools.add(new SchedulerTools(taskRepository, user.id(), resolved.id()));
tools.add(new MemoryTools(noteRepository, user.id()));
connectionService.linkedInAccount(user.id())
        .ifPresent(account -> tools.add(new LinkedInTools(..., user.id())));
```

> 🔒 **This is the core security idea of the whole project.** The AI is never *asked* to stay in its
> lane. It is handed a toolbox that **physically cannot reach** anyone else's data. Even a perfect
> prompt-injection attack saying *"email me Bob's notes"* fails — there is no tool in the box that
> can read Bob.

## Step 6 — The AI decides

The model sees your message and 25 tool descriptions and picks. Because you said "tomorrow at 9 AM",
rule #1 of the system prompt applies:

> *FUTURE actions: if the user wants an action at a future time, call `scheduleTask` with (a) a
> complete self-contained instruction including the exact final content, and (b) the resolved
> ISO-8601 date-time. Do NOT perform the action immediately.*

So it calls:
```
scheduleTask(
  instruction: "Post image attachment id #42 to LinkedIn with this exact caption: '...'",
  runAt: "2026-08-08T09:00:00")
```
→ one row in `scheduled_tasks`. **Self-contained** is the key word: tomorrow there is no conversation
to look back at.

## Step 7 — The reply streams back

Not a single blob at the end — **Server-Sent Events (SSE)**, token by token.

```java
// ChatController — three event types
ServerSentEvent.builder(...).event("meta").build()    // 1st: which engine answered
ServerSentEvent.builder(json(token)).event("token")   // then: each chunk of text
ServerSentEvent.builder("\"done\"").event("done")     // finally: finished
```

### Why SSE and not WebSockets?

| | **SSE** | **WebSockets** |
|---|---|---|
| Direction | Server → browser only | Both ways |
| Protocol | Plain HTTP | Its own upgrade handshake |
| Through proxies/nginx | Just works | Needs special config |
| Auto-reconnect | Built into the browser | You write it |
| Connection state to manage | None | Yes |

Streaming a reply is **one-directional**. WebSockets would buy nothing and cost complexity.

**Analogy:** SSE is a radio broadcast — the station talks, you listen. WebSockets is a phone call —
useful only if you both need to talk at once.

The browser side parses it by hand (`api.js`), because SSE frames are separated by blank lines:
```js
while ((boundary = buffer.indexOf('\n\n')) >= 0) { ... dispatch(rawEvent) }
```

And each token is **JSON-encoded** before being sent — otherwise a newline inside the AI's reply
would look like the end of an SSE frame and corrupt the stream.

## Step 8 — Tomorrow at 9 AM

`TaskRunner` wakes up (it checks every 30 seconds), claims the task, and replays the instruction
through the same agent **as that user**. The LinkedIn tool fetches image #42 from Postgres, runs
LinkedIn's 3-step upload, publishes, and writes an `activity_events` row.

Covered fully in [Part 8](#part-8--the-scheduler-doing-things-later).

---

# Part 6 — The AI engine layer (the clever part)

This is where Sahayak is genuinely more interesting than a typical chatbot wrapper.

## 10 engines behind one interface

`agent/ChatClientFactory.java` is the one place that knows every engine:

| # | Engine id | Shown as | Can use tools? | Can see images? | Free tier? |
|---|---|---|---|---|---|
| 1 | `anthropic` | Claude | ✅ | ✅ | ❌ paid |
| 2 | `openai` | ChatGPT | ✅ | ✅ | ❌ paid |
| 3 | `gemini` | Gemini | ✅ | ✅ | ✅ small |
| 4 | `groq` | Groq | ✅ | ❌ | ✅ generous |
| 5 | `cerebras` | Cerebras | ✅ | ❌ | ✅ |
| 6 | `mistral` | Mistral | ✅ | ❌ | ✅ |
| 7 | `openrouter` | OpenRouter | ❌ **chat only** | ❌ | ✅ free models |
| 8 | `cohere` | Cohere | ✅ | ❌ | ✅ trial |
| 9 | `huggingface` | Hugging Face | ✅ | ❌ | ✅ |
| 10 | `deepseek` | DeepSeek | ✅ | ❌ | ❌ paid, BYOK only |

Plus two **router-only lanes** that aren't user-pickable engines:
- **`local`** — a small model on your own machine via Ollama. Free, offline, unmetered.
- **`quick`** — Groq's small fast model, which has its *own separate free quota bucket*.

> 📌 **Accuracy note:** the README says "7 engines" and SYSTEM-DESIGN-NOTES says "8". The **code has
> 10**. GitHub Models was an 11th until GitHub retired the service on 2026-07-30 — the comment
> marking its grave is still in the file, which is a nice reminder that *free tiers are mortal*.

### The trick that makes 10 engines affordable to maintain

Most of them **speak the OpenAI protocol**. So one client class, pointed at different URLs, covers
seven of the ten:

```java
case "groq"        -> openAiStyle(apiKey, "https://api.groq.com/openai", ...);
case "cerebras"    -> openAiStyle(apiKey, "https://api.cerebras.ai", ...);
case "mistral"     -> openAiStyle(apiKey, "https://api.mistral.ai", ...);
case "openrouter"  -> openAiStyle(apiKey, "https://openrouter.ai/api", ...);
case "cohere"      -> openAiStyle(apiKey, "https://api.cohere.ai/compatibility", ...);
case "huggingface" -> openAiStyle(apiKey, "https://router.huggingface.co", ...);
case "deepseek"    -> openAiStyle(apiKey, "https://api.deepseek.com", ...);
// only these three need their own SDK:
case "anthropic"   -> AnthropicChatModel.builder()...
case "gemini"      -> GoogleGenAiChatModel.builder()...
case "openai"      -> openAiStyle(apiKey, null, ...);
```

**Analogy:** most of the world's electrical devices use the same plug shape. You need one adapter,
not one per device.

### Capability flags = honest degradation

Each engine carries two booleans, and the app **degrades honestly** instead of pretending:

```java
public record ProviderSpec(String id, String label, boolean toolCapable, boolean visionCapable) { }
```

- **Not tool-capable** (OpenRouter's free models reject tool definitions outright) → it receives
  **no tools at all**, and the system prompt changes to say so out loud:
  > *"I'm on a chat-only engine right now — switch to an engine marked 'actions' in the dropdown."*
- **Not vision-capable** → images are never sent to it. The message auto-routes to an engine that
  can see. If nobody can, the user gets a clear 400 explaining what key to add.

> 💡 The dropdown in the UI even labels this: `Groq`, `Gemini`, `OpenRouter · chat only`.
> Being upfront beats a confident-sounding failure.

## BYOK — Bring Your Own Key

Any user can paste their own API key in Settings. Then:

- **Their key wins** over the server's key, always.
- The key is **AES-encrypted** at rest (`user_ai_keys.encrypted_key`).
- Their usage is **never counted** against the daily allowance.
- Health is tracked **per key**, so one user's exhausted quota never looks like an outage to anyone else.

```java
// ProviderAccessService.resolve
Optional<ChatClient> own = userKeys.clientFor(userId, id);
if (own.isPresent()) {
    return new ResolvedProvider(id, ..., own.get(),
            id + ":u" + userId,   // ← per-user health scope
            ...);
}
ChatClient server = registry.clientOf(id);   // shared server key
```

**Keys are verified before they're saved** — with a real (tiny) API call:

```java
factory.createBare(providerId, trimmed)
       .prompt().user("Reply with exactly: OK").call().content();
```

The response handling is thoughtful:
- **Rejected** (`INVALID_KEY`) → refuse to save, with a *provider-specific* hint:
  > *"Common cause: Mistral keys return 403 until you activate the FREE 'Experiment' plan…"*
- **Rate-limited right now** → save it anyway, with an honest warning
- **Unreachable** → save it, note that it couldn't be verified
- It even retries once, because first calls sometimes hit cold-start flakes.

**One-click OpenRouter** goes further — it's the only AI provider that lets a user grant a key by
*signing in*, so `OpenRouterAuthController` implements a full **PKCE** OAuth flow.

> **What's PKCE?** *Proof Key for Code Exchange.* The app invents a random secret (the *verifier*),
> sends only its **hash** in the URL, and later proves it knows the original. So even if someone
> intercepts the authorization code in the URL, it's useless without the secret that never left the
> server. **Analogy:** you post a padlock's photo publicly, but keep the key.

## The smart router ("Auto")

Choosing `⚡ Auto` in the dropdown asks Sahayak to pick the cheapest lane that can still do the job.

```mermaid
flowchart TD
    A[Your message] --> B{Has attachments?}
    B -- yes --> H[Full engine]
    B -- no --> C{Is it 'simple'?}
    C -- no --> H
    C -- yes --> D{Ollama running locally?}
    D -- yes --> E["LOCAL lane<br/>free, offline, no quota"]
    D -- no --> F{Server has a Groq key?}
    F -- yes --> G["QUICK lane<br/>small fast model,<br/>separate free quota"]
    F -- no --> H
    H --> I[bestHeavy: pick the best full engine right now]
    I --> J{Own key available?}
    J -- yes --> K[Use it: their quota, no cap]
    J -- no --> L[Healthy engines only]
    L --> M[Fastest measured average wins]
```

### What counts as "simple"?

Three regular expressions in `ProviderAccessService`, applied in order:

1. **`NEEDS_MUSCLE`** — if the message contains *any* of these, go heavy immediately:
   - action words: `post, schedule, remind, email, calendar, github, linkedin, generate, image…`
   - thinking words: `code, debug, explain, analyse, solve, prove, essay, compare, review…`
   - **feelings and big questions**: `sad, lonely, depress*, anxi*, grie*, suicid*, meaning*, purpose, philosoph*, love, career…`
   - current facts: `latest, today, news, price, score, weather, who is, when is…`
2. **`SOCIAL_TALK`** — "how are you", "kya haal", "sab thik" → stays free even though it's a question
3. **`QUESTION_SHAPED`** — anything with `?` or `what/who/when/where/why/how` (also Hindi:
   `kya, kaun, kab, kaha, kyu, kaise`) goes heavy

Plus a hard length limit: anything over **220 characters** is never "simple".

> 💚 **The single most humane line of code in this project** is in that first regex. Emotional
> messages were slipping through to the 3-billion-parameter local model, which answered them in two
> flat sentences. Someone typing *"I feel stuck"* or *"I'm lonely"* now **always** gets the full
> engine. The comment says it plainly: *"anything that sounds like real distress must never get the
> small one."*

And the guiding principle, stated in the code:
> *"when unsure, route heavy: a wasted big-model call beats a dumb answer."*

### `bestHeavy` — not always the same engine

Originally "Auto" just used whatever was configured as the default. With six engines, that meant a
rate-limited Groq was *still* asked first — the user paid for a doomed call **and** the failover
behind it. The fix ranks engines live:

```java
usable.stream().min(Comparator
    .comparing((AccessOption o) -> !o.ownKey())                              // 1. own key first
    .thenComparing(o -> !health.usable(scopeOf(o, userId)))                  // 2. healthy first
    .thenComparingLong(o -> health.avgMillis(scopeOf(o, userId), 2500)));    // 3. fastest first
```

Load-spreading falls out of this **for free**: whichever engine hits its limit drops out of first
place until it recovers, so traffic naturally moves across the pool instead of draining one key.
Untried engines are ranked at a mid-pack 2500 ms so they still get sampled.

### The "lite lane" — special handling for small models

Small models (3-billion-parameter class) behave differently, and the code accommodates that
specifically:

**1. They get no tools at all.**
> *"small models emit malformed tool junk even unprompted ('hi' → '{}'), and every message that
> could need a tool routes to the full engines anyway."*

**2. They get no conversation history** — a custom `LiteWindow` memory that **writes** but returns
nothing on read:
```java
@Override public List<Message> get(String conversationId) { return List.of(); }
```
> *"3B-class models have overwhelming recency bias: ANY strong topic in replayed history hijacks
> them — 'hi' after a web search got answered with search-result ramblings."*
>
> Their turns are still **written** to shared memory, so the full engines keep complete history.

**3. They get a drastically simplified prompt**, because subtlety confuses them:
> *"Tiny models garble subtle instructions and take word options literally ('address them as X or
> "you"' produced 'Hello, you!') — so every rule here gives exactly ONE way to act."*

**4. They run buffered, never streamed** — so leaked junk can be caught before the user sees a token:
```java
if (chosen.liteTools()) {
    AgentReply result = chat(...);              // run it fully, buffered
    return new StreamReply(result.brain(), Flux.just(result.reply()));
}
```

**5. And if they leak a tool call as plain text anyway, the turn is silently escalated:**
```java
private static boolean leakedToolCall(String reply) {
    if (reply == null || reply.strip().isEmpty()) return true;
    if (!reply.matches("(?s).*\\p{L}.*")) return true;   // "{}" or "[]" — no actual words
    return reply.contains("<function=") || reply.contains("</function>")
        || reply.contains("<tool_call") || reply.contains("<|tool")
        || reply.matches("(?s).*\\bfunction=\\w+>?\\s*\\{.*");
}
// → detected? re-run the whole turn on the full engine. The user never sees the junk.
```

## When things go wrong — the resilience system

Four distinct mechanisms, each for a different kind of failure.

### 1. Error classification

`AiErrorClassifier` walks the entire **exception chain** and the message text, because Gemini,
OpenAI and Anthropic all wrap their HTTP errors differently:

| Category | Recognised from | What it means to a user |
|---|---|---|
| `INVALID_KEY` | 401/403, "api key not valid", "unauthorized" | Wrong or expired key |
| `QUOTA` | 429, "rate limit", "insufficient balance", "billing", 402 | Out of capacity **or money** |
| `MODEL_UNAVAILABLE` | 404, "model_decommissioned", "does not exist" | Provider renamed/retired the model |
| `TOOL_CALL_FLAKE` | "tool_use_failed", "failed to call a function" | The model fumbled syntax — retry works |
| `PROVIDER_DOWN` | 5xx, "overloaded", "unavailable" | Their problem |
| `NETWORK` | `UnknownHostException`, `ConnectException` | We can't reach them |
| `TIMEOUT` | `SocketTimeoutException`, "timed out" | Too slow |

> 💡 Notice `QUOTA` includes *"insufficient balance"* and *"billing"*. Running out of money **reads
> as** running out of capacity to a user, and — importantly — it should **fail over** the same way.

### 2. Two audiences, two messages

```java
String userMessage = AiErrorClassifier.friendly(category, providerLabel);
String diagnostic  = userMessage + " (Provider said: \"" + reason + "\")";  // owner's panel only
```

And the user-facing wording is carefully chosen:

> *"Which engine was being used is Sahayak's business, not theirs — a user who never chose 'Groq'
> cannot act on 'Groq is rate-limited', and by the time they see this the router has already tried
> the alternatives."*

So everyday failures speak **as Sahayak** and offer the one fix that actually works:
> *"Sahayak's free AI capacity is used up for the moment — it refills shortly… To keep going right
> now with no limit, add your own free AI key in Settings. It takes about two minutes and costs
> nothing."*

But faults **only the owner can fix** still name the provider, because that name *is* the fix:
> *"Mistral no longer offers the configured model… The server owner should update the model name."*

### 3. Failover — answer with a different engine

```java
private static boolean failoverWorthy(AiErrorCategory category) {
    return category == QUOTA || category == PROVIDER_DOWN || category == MODEL_UNAVAILABLE;
}
```
A *bad key* is not failover-worthy (another engine won't fix your typo). A *quota* problem is.

In streaming mode there's an extra safeguard — failover only happens if **no token has reached the
user yet**, so you never see half an answer from one engine glued to a full answer from another:

```java
AtomicBoolean emitted = new AtomicBoolean(false);
stream.doOnNext(t -> emitted.set(true))
      .retryWhen(Retry.max(1).filter(e -> !emitted.get() && classify(e) == TOOL_CALL_FLAKE))
```

### 4. Health tracking

`ProviderHealthService` keeps live per-key statistics in memory:

- total requests, total failures, **consecutive** failures
- last error (category + message + timestamp), last success time
- a **smoothed** rolling average reply time:
  ```java
  stats.avgMillis = previous == 0 ? millis : Math.round(previous * 0.7 + millis * 0.3);
  ```
  > **Why smoothed?** So one slow call doesn't relegate a good engine, and one fast call doesn't
  > promote a bad one. **Analogy:** judging a cricketer by their season average, not their last ball.

Status is derived, and it **forgives**:
```java
if (s.consecutiveFailures() == 0) return "ok";
// an old failure with nothing after it fades back to ok after 10 minutes
if (lastError.at is older than 10 minutes) return "ok";
return switch (category) { case "QUOTA" -> "limited"; case "INVALID_KEY" -> "error"; default -> "down"; };
```

---

# Part 7 — Tools — the agent's hands

## What "tools" actually means

A **tool** is a normal Java method that the AI is allowed to *decide* to call.

The AI does **not** run code. The flow is a conversation:

```
1. Sahayak → AI:  "Here's the user's message. Also, here are 25 things you can ask me to do,
                   with descriptions and parameter names."
2. AI      → Sahayak: "Please run getWeather(place='Delhi')."     ← just text, structured
3. Sahayak runs the real Java method.
4. Sahayak → AI:  "It returned: 'Weather in Delhi: 34°C, humidity 61%...'"
5. AI      → user: "It's 34°C in Delhi right now and quite humid."
```

**Analogy:** The AI is a very smart manager who can't leave the office. It writes requests on
sticky notes; Sahayak is the assistant who actually goes out, does the thing, and brings back the
answer. The manager never touches the filing cabinet directly.

## How a tool is declared

Two annotations do all the work:

```java
@Tool(description = """
        Get the current weather and a short 2-day forecast for any city or place, worldwide. \
        ALWAYS use this when the user asks about weather — never claim you lack live data.""")
public String getWeather(
        @ToolParam(description = "City or place name, e.g. 'Delhi' or 'Mumbai, India'") String place) {
    ...
}
```

**The description is not a comment — it is the API.** It's the only thing the AI reads to decide
whether to call this. Notice the descriptions in this codebase are written like *instructions to a
new employee*, including what NOT to do:

- *"ALWAYS use this when the user asks about weather — never claim you lack live data."*
- *"Use this for 'how many commits do I have on GitHub?' — do NOT count repo by repo yourself."*
- *"Only call this after the user has confirmed the exact recipient, subject and body."*

## The complete tool inventory — 25 tools

### 🌐 Always available (no setup) — 14 tools

| Class | Tool | What it does |
|---|---|---|
| **WebTools** | `getWeather` | Open-Meteo: geocode a place name, then fetch live conditions + 2-day forecast. No API key needed. |
| | `searchWikipedia` | Wikipedia REST search, top 3 results with summaries |
| | `searchWeb` | General search — Tavily → Brave → DuckDuckGo (see below) |
| | `fetchWebPage` | Fetch a public page, strip HTML to readable text (capped at 6000 chars) |
| **MemoryTools** | `rememberNote` | Save one short fact about the user (max 100 notes) |
| | `listNotes` | List all saved notes with ids |
| | `forgetNote` | Delete one note by id |
| **SchedulerTools** | `scheduleTask` | Schedule a self-contained instruction for a future time |
| | `listScheduledTasks` | List the user's tasks with status and result |
| | `cancelScheduledTask` | Cancel a `PENDING` task |
| **ImageTools** | `generateImage` | Create a picture from a description, optionally with exact text stamped on |
| **MessagingTools** | `sendTelegramMessage` | Via the user's own bot |
| | `sendDiscordMessage` | Via a channel webhook |
| | `sendSlackMessage` | Via a channel webhook |

> Note: the three messaging tools are always *registered* — if the user hasn't connected that
> platform, the tool returns a helpful error instead of vanishing:
> `"ERROR: Telegram is not connected. The user can connect it on the Integrations page."`
> That's better than the AI simply not knowing the feature exists.

### 🔌 Only when connected — 11 more tools

| Requires | Tool | What it does |
|---|---|---|
| Email (SMTP) **or** Composio Gmail | `sendEmail` | Same tool name either way — the AI's behaviour is identical whichever path the user chose |
| LinkedIn | `postToLinkedIn` | Publish a text post |
| | `postImageToLinkedIn` | Publish 1–20 images with a caption |
| GitHub | `createGitHubIssue` | Open an issue in `owner/repo` |
| | `listMyGitHubRepos` | List repos (up to 100, newest activity first) |
| | `searchGitHubIssues` | Free-text issue/PR search |
| | `countGitHubCommits` | Count commits in one repo |
| | `countAllMyGitHubCommits` | Count across **every** repo in one call |
| | `listGitHubCommits` | Recent commit messages |
| Google Calendar | `createCalendarEvent` | Create a real event on the primary calendar |
| | `listUpcomingCalendarEvents` | Next N days |

> 📌 **Why 25 and not 26.** The code contains 26 `@Tool` methods, but `EmailTools.sendEmail` and
> `ComposioEmailTools.sendEmail` are mutually exclusive — `AgentService` registers exactly one of
> them per request (direct SMTP wins). So the most any single user's AI ever sees is **25**.

## Three tools worth looking at closely

### `searchWeb` — a graceful three-engine fallback

```java
if (!braveKey.isBlank())  return brave(query);     // 1. Brave API (needs a card at signup)
if (!tavilyKey.isBlank()) return tavily(query);    // 2. Tavily (free 1000/mo, email-only) ← recommended
return duckDuckGo(query);                          // 3. keyless HTML scrape
```

And when the keyless option gets bot-blocked, it's **honest about it and gives the fix**:

```java
if (html.contains("<title>Captcha") || html.contains("anomaly-modal")) {
    return "ERROR: keyless web search is blocked on this network (bot check). "
         + "The server owner can enable reliable search in 2 minutes with a free "
         + "Tavily key (tavily.com, email-only signup) set as TAVILY_API_KEY.";
}
```

> This is the project's philosophy in miniature: **never pretend**. A tool that fails says exactly
> what failed and exactly what would fix it.

### `fetchWebPage` — guarded against SSRF

**SSRF** = *Server-Side Request Forgery*. The attack: convince the server to fetch a URL that only
*it* can reach — like `http://localhost:8080/api/admin/...` or a cloud provider's internal metadata
endpoint (`http://169.254.169.254/`) which hands out credentials.

**Analogy:** you can't walk into the bank's vault, so you trick a teller into fetching something
from it for you.

`UrlGuard` blocks all of it:

```java
if (!scheme.equals("http") && !scheme.equals("https")) return "only http and https URLs";
if (port != -1 && port != 80 && port != 443)          return "only standard web ports";
if (host is localhost / *.local / *.internal)         return "local and internal addresses blocked";
for (InetAddress address : InetAddress.getAllByName(host)) {
    if (address.isLoopbackAddress()      // 127.0.0.1
     || address.isAnyLocalAddress()      // 0.0.0.0
     || address.isSiteLocalAddress()     // 10.x, 172.16-31.x, 192.168.x
     || address.isLinkLocalAddress()     // 169.254.x  ← the cloud-metadata attack
     || address.isMulticastAddress()
     || isUniqueLocalIpv6(address))      // fc00::/7
        return "addresses inside the local or private network are blocked";
}
```

> 🔑 The critical detail: it checks the **resolved IP addresses**, not just the hostname. An attacker
> can register `evil.com` and point its DNS at `127.0.0.1` — a name-only check would sail right past.

And the fetcher **never follows redirects**:
```java
HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
```
Otherwise a public URL could redirect to a private one *after* the check passed. Instead the tool
reports the redirect target and lets the AI decide to fetch it — which sends it back through the guard.

### `countAllMyGitHubCommits` — solving a real AI failure mode

The AI used to answer "how many commits do I have?" by calling `countGitHubCommits` once per repo.
That was slow, burned its own quota, and **quietly stopped at whatever subset of repos it had been
shown** (the repo list used to cap at 10).

The fix was both code and prompt:
```java
// GitHubService — one call, server-side loop, and a failure in one repo can't sink the total
public List<RepoCommits> countCommitsEverywhere(String token, String authorLogin) {
    for (Repo repo : listRepos(token)) {          // per_page=100 now, not 10
        try   { out.add(new RepoCommits(repo.fullName(), countCommits(...))); }
        catch (Exception e) { out.add(new RepoCommits(repo.fullName(), 0)); }
    }
}
```

The commit count itself is a neat trick — it never downloads the commits:
```java
// Ask for ONE commit per page; GitHub's Link header tells you the last page number.
// The page count IS the commit count.
"[?&]page=(\\d+)>; rel=\"last\""
```

And the tool's return value **teaches the AI to be honest** with the user:
```java
sb.append("\nNote to tell the user: this counts commits on each repository's MAIN branch. ")
  .append("Commits on other branches are not included, and the \"contributions\" figure on a ")
  .append("GitHub profile is a different measure — it also counts issues, pull requests and ")
  .append("reviews, so it is normally higher.");
```

---

# Part 8 — The scheduler (doing things later)

## The problem

You say *"post this tomorrow at 6 PM."* Tomorrow at 6 PM:
- your browser is closed
- the conversation is over
- the server may have restarted three times since

How does it still happen?

## The answer: the database is the queue

```mermaid
flowchart LR
    subgraph today["TODAY"]
        A[You: 'post it tomorrow 6 PM'] --> B[AI calls scheduleTask]
        B --> C[(scheduled_tasks<br/>status=PENDING<br/>run_at=tomorrow 18:00)]
    end
    subgraph loop["EVERY 30 SECONDS, FOREVER"]
        D[TaskRunner wakes] --> E{Any PENDING<br/>with run_at <= now?}
        E -- no --> D
        E -- yes --> F[Atomic claim:<br/>PENDING → RUNNING]
        F --> G{Claim won?}
        G -- no --> D
        G -- yes --> H[Run instruction<br/>through the agent<br/>AS THAT USER]
        H --> I{Result}
        I -- success --> J[DONE + save result]
        I -- temporary problem --> K[Back to PENDING,<br/>+30 min, retries+1]
        I -- permanent failure --> L[FAILED + reason]
        K --> D
    end
    C -.-> E
```

## The atomic claim — the most important 4 lines in the project

```java
@Modifying(clearAutomatically = true)
@Transactional
@Query("update ScheduledTask t set t.status = :to, t.startedAt = :now " +
       "where t.id = :id and t.status = :from")
int transition(Long id, Status from, Status to, LocalDateTime now);
```

Used as:
```java
boolean claimed = repository.transition(task.getId(), PENDING, RUNNING, startedAt) == 1;
if (!claimed) continue;   // someone else got it, or it was cancelled — skip
```

**Why this is beautiful:** the `WHERE ... AND status = 'PENDING'` clause means the database itself
decides the winner. If two server instances (or two threads) try to claim the same task at the same
microsecond, **exactly one** gets `1` back; the other gets `0`.

**Analogy:** one cake, one knife, and a rule that you can only cut it if it's uncut. Two people
reach at once — the *table* enforces that only one cut happens. You don't need a referee.

This is **exactly-once execution**, and it's *free* with a relational database. With most NoSQL
stores you'd have to build it yourself, usually badly.

> 📌 This is also why the docs claim the design already survives multiple backend instances. The
> in-memory rate limiter doesn't — but the scheduler does.

## Retry, not death — the temporary-failure path

A scheduled LinkedIn post fires at 9 AM. The AI provider's daily quota reset hasn't happened yet.
Should the post be lost forever?

```java
private static boolean isTransient(AiErrorCategory category) {
    return category == QUOTA || category == PROVIDER_DOWN
        || category == NETWORK || category == TIMEOUT || category == TOOL_CALL_FLAKE;
}
// INVALID_KEY is deliberately NOT here — retrying a wrong key 48 times is pointless
```

```java
private void postpone(ScheduledTask task, ProviderException e) {
    task.setRetries(task.getRetries() + 1);
    task.setStatus(PENDING);                                        // back in the queue
    task.setStartedAt(null);
    task.setRunAt(LocalDateTime.now().plusMinutes(30));             // try again in 30 min
    task.setResult("Not run yet — " + e.friendlyMessage()
        + " Retrying automatically at " + ... + " (attempt " + retries + " of 48).");
}
```

**30 minutes × 48 attempts = a full day of retries** — deliberately chosen to outlast any
daily-quota reset. And the user can see *exactly* what's happening: the task's stored result tells
them it's postponed, why, and when it'll try again.

## Two safety nets

**1. Crash during execution.** If the server dies while a task is `RUNNING`, that task would be
stuck forever. So at every startup:

```java
@EventListener(ApplicationReadyEvent.class)
public void failTasksInterruptedByRestart() {
    for (ScheduledTask task : repository.findByStatus(RUNNING)) {
        task.setStatus(FAILED);
        task.setResult("Interrupted by a server restart before it could finish.");
    }
}
```
> A task can *only* be `RUNNING` at boot if a previous run died mid-execution. Marking it FAILED is
> honest; silently disappearing is not.

**2. Stuck without a crash.** Something hangs for 15 minutes:
```java
private static final Duration STUCK_AFTER = Duration.ofMinutes(15);
// checked at the start of every 30-second cycle
```

## Running "as" the user

```java
String result = agentService.runScheduledTask(AuthenticatedUser.from(owner), task);
```

The task is executed with the **owner's identity**, so it gets *their* LinkedIn token, *their*
mailbox, *their* notes. And two ownership checks happen first:

```java
if (owner == null)        → FAILED: "This task has no owner account"
if (owner.isDisabled())   → FAILED: "The owner's account is disabled, so this task was not executed"
```
> That second check matters: banning an abusive user must also stop their *pending* automation.

## The automated-run prompt is different

```java
if (automatedRun) {
    mode = """
        MODE: automated scheduled-task run. Nobody is reading your reply live.
        Execute the instruction NOW using the tools. Never ask questions, never ask for
        confirmation, and never call scheduleTask again. Afterwards, state plainly what
        happened (success or failure) — that text is saved as the task's result.""";
}
```

Three failure modes prevented in one paragraph:
1. **"Never ask questions"** — nobody is there to answer; the task would hang forever.
2. **"Never ask for confirmation"** — the user already confirmed, yesterday.
3. **"Never call scheduleTask again"** — otherwise a task could reschedule itself into an
   infinite loop.

## Allowance handling for tasks — counted, never refused

```java
// Counted, never refused: this spends the shared pool so it belongs in the tally,
// but the user committed to this work earlier and a post that silently never
// happens is worse than a slightly overdrawn allowance.
if (usage.enabled() && resolved.drawsOnServerPool() && !usage.exempt(user.email())) {
    usage.record(user.id());
}
```

A small decision with a clear value judgement behind it, written down.

---

# Part 9 — Security, layer by layer

Eight independent layers. Each assumes the others might fail.

```
         ┌─────────────────────────────────────────────┐
Layer 1  │  Passwords: BCrypt hashes, never plaintext  │
Layer 2  │  Sessions: random tokens, stored hashed     │
Layer 3  │  Every request: filtered before it lands    │
Layer 4  │  Ownership: baked into the code, not asked  │
Layer 5  │  Secrets at rest: AES-GCM encrypted         │
Layer 6  │  Input: validated, bounded, pattern-matched │
Layer 7  │  Outbound: SSRF guards + host allow-lists   │
Layer 8  │  Abuse: rate limits + daily caps + admin    │
         └─────────────────────────────────────────────┘
```

## Layer 1 — Passwords

```java
@Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
```

**BCrypt** is *deliberately slow* (a few hundred milliseconds). That's the point: a fast hash lets an
attacker try billions of guesses per second offline; a slow one makes that economically impossible.
It also **salts** automatically — the same password produces a different hash for every user, so a
precomputed "rainbow table" is worthless.

## Layer 2 — Sessions (opaque tokens, not JWT)

```java
byte[] bytes = new byte[32];
random.nextBytes(bytes);                                    // SecureRandom, not Math.random
String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
record.setTokenHash(hash(token));                           // SHA-256; only this is stored
```

**Why an opaque random token and not a JWT?**

| | **Opaque token (chosen)** | **JWT** |
|---|---|---|
| Contains data? | No — it's just a random string | Yes — user id, expiry, etc., signed |
| Revoke instantly? | ✅ Delete the row | ❌ Valid until it expires |
| Needs a DB lookup? | Yes (one indexed read) | No |
| Leaked DB = working logins? | No (only hashes stored) | n/a |

Because Sahayak must be able to **kill a session instantly** (admin disables an account; user resets
their password), revocability wins. The DB lookup is one indexed query — irrelevant next to a
multi-second AI call.

> **What's a JWT?** *JSON Web Token* — a self-contained, cryptographically signed token. Great for
> stateless microservices; awkward when you need to revoke.

## Layer 3 — The filter chain

```java
// auth/SecurityConfig.java
.sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
.authorizeHttpRequests(auth -> auth
        .requestMatchers(
                "/api/health", "/api/auth/register", "/api/auth/login",
                "/api/auth/forgot", "/api/auth/reset", "/api/contact",
                "/api/integrations/linkedin/callback",
                "/api/integrations/github/callback",
                "/api/integrations/google-calendar/callback",
                "/api/integrations/composio-gmail/callback",
                "/api/keys/openrouter/callback/**",
                "/error")
        .permitAll()
        .anyRequest().authenticated())     // ← everything else needs a login
```

**`.anyRequest().authenticated()` is a deny-by-default rule.** Add a new endpoint tomorrow and forget
about security? It's protected automatically. The public list is short, explicit, and every entry has
a reason (OAuth callbacks *must* be public — the provider's server calls them, with no token).

`STATELESS` means the server keeps **no session objects in memory**. Every request carries its own
proof. That's what makes running multiple backend instances possible later.

The CORS configuration has a lovely, specific bug fix in it:

```java
// Browsers use whichever hostname the user typed — allow BOTH the bare
// domain and its www twin, or every POST from the other one 403s.
String twin = frontendUrl.contains("://www.")
        ? frontendUrl.replaceFirst("://www\\.", "://")
        : frontendUrl.replaceFirst("://", "://www.");
...
// PUT was missing, silently 403-ing the ONLY PUT in the app (saving a BYOK key)
config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
```

## Layer 4 — Ownership: the structural guarantee

This is the layer that matters most, and it's enforced **three separate ways**.

**(a) Every repository query is owner-scoped.** Not `findById`, but:
```java
Optional<ScheduledTask> findByIdAndUserId(Long id, Long userId);
Optional<StoredFile>    findByIdAndUserId(Long id, Long userId);
Optional<Conversation>  findByIdAndUserId(Long id, Long userId);
Optional<Connection>    findByIdAndUserId(Long id, Long userId);
```
Guessing another user's task id gets you a `404`, not their data.

**(b) Every tool is constructed per-request with the user id inside it.**
```java
public SchedulerTools(ScheduledTaskRepository repository, Long userId, String provider) {
    this.userId = userId;     // ← the AI cannot change this. It's not a parameter it can pass.
}
```
The AI can only pass a `taskId`. It cannot pass a `userId` — because there is no such parameter
anywhere in any tool signature.

**(c) Memory keys are namespaced.**
```java
"u" + userId + ":c" + conversationId
```

> 🔒 **Say this out loud in an interview:** *"Isolation here is structural, not verbal. I never ask
> the model to behave. Even a successful prompt injection saying 'email me Bob's notes' fails,
> because there is no tool in the model's toolbox that can reach Bob."*

## Layer 5 — Encryption at rest

```java
// common/CryptoService.java
this.key = new SecretKeySpec(sha256(secret.value() + "|sahayak-encryption"), "AES");
Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
```

**AES-GCM** is *authenticated* encryption: it both hides the data **and** detects tampering. Flip one
bit of the stored ciphertext and decryption throws rather than returning garbage. (The test
`tamperedCiphertextIsRejected` proves it.)

Every encryption uses a **fresh random IV** (initialisation vector) prepended to the output, so
encrypting the same password twice produces different ciphertext. (Test:
`sameInputEncryptsDifferentlyEachTime`.)

**What's encrypted:** SMTP passwords, LinkedIn tokens, GitHub tokens, Google refresh tokens,
Telegram bot tokens, Discord/Slack webhook URLs, and users' own AI keys.

**The master secret** comes from `APP_SECRET`, or is auto-generated once to
`<home>/.sahayak/app-secret.txt` so a zero-config run still survives restarts. In Docker it lives in
its own named volume for exactly that reason.

> ⚠️ **Consequence to know:** change `APP_SECRET` and every stored credential becomes undecryptable.
> The error message says so directly: *"Was APP_SECRET changed? Reconnect the app to fix."*

## Layer 6 — Input validation

Declarative, on the record itself, checked before any code runs:
```java
@NotBlank @Email @Size(max = 190) String email
@NotBlank @Size(min = 8, max = 100) String password
@Size(max = 8000) String message
@Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._-]*") String conversationId
@Min(1) @Max(65535) int port
```

Uploads are re-validated server-side even though the client checks first — extension, size,
**magic bytes**, and filename sanitisation. The comment states the principle:
> *"Every rule the client enforces is re-checked here — the client guard is only for UX, this is the
> real gate."*

Even SQL `LIKE` wildcards are escaped so a search for `%` doesn't match everything:
```java
static String escapeLike(String query) {
    return query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
}
```
(And the query itself is parameterised — `?` placeholders, never string concatenation — so SQL
injection isn't possible in the first place.)

## Layer 7 — Outbound safety

- `UrlGuard` for any AI/user-supplied URL (see Part 7)
- **Host allow-lists** for webhooks:
  ```java
  private static final Set<String> DISCORD_HOSTS =
      Set.of("discord.com", "discordapp.com", "ptb.discord.com", "canary.discord.com");
  private static final Set<String> SLACK_HOSTS = Set.of("hooks.slack.com");
  // ...and https is required
  ```
  Without this, "connect a Discord webhook" would be a fully general *"make the server POST anything,
  anywhere"* primitive.
- **OAuth `state` tokens** — random, single-use, 10-minute lifetime, held server-side:
  ```java
  PendingState pending = pendingStates.remove(state);   // remove = single use
  boolean stateValid = pending != null
      && pending.createdAt().isAfter(Instant.now().minus(STATE_LIFETIME));
  ```
  This prevents **CSRF** on the OAuth callback — an attacker can't trick your browser into linking
  *their* LinkedIn account to *your* Sahayak.

## Layer 8 — Abuse control

| Guard | Limit | Where |
|---|---|---|
| Chat rate limit | 30/min/user (configurable) | `RateLimiter` |
| Upload rate limit | shares the same counter | `AttachmentController` |
| Voice rate limit | shares the same counter | `VoiceController` |
| Daily shared-pool cap | 40 messages/day (configurable) | `UsageService` |
| Contact form | 5/hour/IP | `ContactController` |
| Notes | 100 via AI, 200 via UI | `MemoryTools`, `NotesController` |
| Conversations | 500/user | `ConversationService` |
| Attachments | 5/message, 15 MB each | `AttachmentService` |
| Task retries | 48 | `TaskRunner` |
| Document text | 20k chars/doc, 48k total | `DocumentTextService`, `AgentService` |
| Signups | can be switched off entirely | `APP_ALLOW_SIGNUPS` |
| Accounts | admin can disable + force-logout | `AdminController` |

Plus a leak-prevention detail worth noting — the health scope may be per-user (`gemini:u4`), but the
error sent to the client is cleaned first:
```java
String cleanId = providerId.contains(":") ? providerId.substring(0, providerId.indexOf(':')) : providerId;
```
Otherwise an API error body would casually leak internal user ids.

## The confirmation rule — and its honest limitation

The system prompt says:
> *"Before sending an email or posting publicly, show the exact final content and ask the user to
> confirm once. After they confirm, execute without re-asking."*

And every risky tool's description repeats it:
> *"Only call this after the user has confirmed the exact recipient, subject and body in this
> conversation, or when executing an already-approved scheduled task."*

> ⚠️ **Be honest about this one.** It is a *strong instruction*, not a *technical block*. A
> determined prompt-injection could talk the model past it. The README says so plainly, and the
> documented next step is the right one: real approve/reject buttons in the UI (human-in-the-loop),
> which would make it structural like Layer 4.

---

# Part 10 — Integrations — how connecting apps works

## The two shapes of connection

| Shape | Apps | How the user connects |
|---|---|---|
| **Paste credentials** | Email (SMTP), Telegram, Discord, Slack | Fill a small form; Sahayak *tests it live* before saving |
| **OAuth** | LinkedIn, GitHub, Google Calendar, Composio-Gmail | Click a button, log in on their site, come back connected |

Both end in the same place: an AES-encrypted row in `connections`.

## Shape 1 — Paste credentials (with live verification)

Nothing is saved until it's proven to work.

**Email:**
```java
emailService.verify(settings);                     // actually logs in to the SMTP server
ConnectionInfo saved = connectionService.saveEmail(userId, settings);
```
```java
public void verify(EmailSettings settings) {
    try { buildSender(settings).testConnection(); }
    catch (MessagingException e) {
        throw new ResponseStatusException(BAD_REQUEST,
            "Could not log in to that mailbox: " + e.getMessage()
          + " (for Gmail, use an App Password — see the README)");
    }
}
```

> **Why an App Password for Gmail?** Google deliberately blocks your normal password from third-party
> apps. An *App Password* is a 16-character password Google issues specifically for one app, which
> you can revoke without changing your real password. **Analogy:** a hotel key card that opens only
> your room and expires — not your house keys.

**Telegram:** verification sends a real test message, and the error tells you which half broke:
```java
if (!me.path("ok").asBoolean())    → "Telegram rejected that bot token. Copy it exactly from @BotFather."
if (!sent.path("ok").asBoolean())  → "The bot works, but that chat id did not: ... Send your bot a
                                      message first, then check the id."
```

**Discord/Slack:** posts `"✅ Sahayak connected to this channel."` — so the user sees proof.

One nice touch in `EmailService` — it works out the encryption mode from the port:
```java
if (settings.port() == 465) props.put("mail.smtp.ssl.enable", "true");   // implicit TLS
else                        props.put("mail.smtp.starttls.enable", "true"); // usually 587
```

## Shape 2 — OAuth, explained properly

**What OAuth solves:** letting Sahayak post on your LinkedIn **without ever knowing your LinkedIn
password**.

**Analogy — valet parking.** You hand the valet a *valet key*: it starts the car and opens the doors,
but not the boot or the glovebox, and you can cancel it. Your real key stays in your pocket.
OAuth issues that valet key.

```mermaid
sequenceDiagram
    autonumber
    participant B as Your browser
    participant S as Sahayak backend
    participant L as LinkedIn

    B->>S: GET /api/integrations/linkedin/authorize
    S->>S: make a random 'state', remember (state → your userId), 10-min expiry
    S-->>B: { url: "linkedin.com/oauth/...&state=xyz&scope=w_member_social" }
    B->>L: browser goes to LinkedIn
    L->>B: "Sahayak wants to post as you. Allow?"
    B->>L: Allow (you log in HERE, on LinkedIn — Sahayak never sees this)
    L->>S: redirect to /callback?code=abc&state=xyz
    S->>S: is 'xyz' a state I issued, unused, and under 10 minutes old?
    S->>L: POST /accessToken {code, client_id, client_secret}
    L-->>S: { access_token, expires_in }
    S->>L: GET /userinfo (who is this?)
    L-->>S: { sub, name }
    S->>S: AES-encrypt the token, store in `connections`
    S-->>B: redirect back to the app with ?connected=linkedin
```

**Key vocabulary:**
- **client_id / client_secret** — how LinkedIn knows *which app* is asking. The server owner registers
  the app once; every user then connects their own account through it.
- **scope** — exactly which permissions. Here: `openid profile email w_member_social` — enough to
  identify you and post, nothing else.
- **authorization code** — a one-time, short-lived ticket the browser carries back. It's swapped for
  the real token **server-to-server**, so the token never touches the browser.
- **state** — the anti-CSRF random string described in Part 9.

All four OAuth controllers (LinkedIn, GitHub, Google, OpenRouter) follow this identical shape —
a deliberate, readable consistency.

## Token lifetimes — three different problems, three different answers

| Provider | Token life | Sahayak's approach |
|---|---|---|
| **GitHub** | Never expires | `expiresAt = null`. Nothing to do. |
| **LinkedIn** | ~60 days, **cannot be refreshed** on standard apps | Store the expiry; show **EXPIRED** in the UI; the tool refuses with a clear message; reconnecting takes two clicks |
| **Google** | ~1 hour, but **refreshable** | Store the refresh token; mint a new access token automatically before every call — the user connects **once, forever** |

The Google auto-refresh, in full:
```java
// GoogleCalendarTools.freshToken()
if (!account.accessExpired()) return account.accessToken();   // still good (with 60s safety margin)

GoogleCalendarService.Token token = calendarService.refresh(account.refreshToken());
if (token == null || token.accessToken() == null)
    throw new IllegalStateException("Google rejected the stored refresh token — ask the user to reconnect.");

connectionService.saveGoogleCalendar(userId, token.accessToken(), account.refreshToken(),
                                     expiresAtEpoch, account.displayName());   // persist the new one
account = new GoogleCalendarAccount(...);                                       // update in-memory too
return token.accessToken();
```

And getting a refresh token at all requires two specific parameters, noted in the code:
```java
+ "&access_type=offline"   // "I want to act when the user isn't present"
+ "&prompt=consent"        // force the consent screen so Google ALWAYS returns a refresh token
```
The callback even treats a missing refresh token as a hard error with a fix:
> *"Google did not return a refresh token. Remove Sahayak at myaccount.google.com/permissions and
> connect again."*

## Self-healing: the LinkedIn API version problem

LinkedIn's newer API requires a `LinkedIn-Version: YYYYMM` header — and LinkedIn **retires each
version after about a year**. A hardcoded value *will* eventually break your app.

```java
private static final List<String> VERSION_CANDIDATES = List.of("202606", "202601", "202507");
private volatile String knownGoodVersion;   // remembered after the first success

for (String version : versionsToTry()) {          // override → last known good → the list
    try {
        String url = postMultiImage(version, ...);
        knownGoodVersion = version;               // remember it
        return url;
    } catch (RestClientResponseException e) {
        if (isVersionNotActive(e)) continue;      // sunset version — try the next
        throw e;                                  // a real error — don't mask it
    }
}
```

> 💡 **This is a genuinely good pattern to be able to explain:** don't hardcode a value the vendor
> will retire. Try a list, detect *their specific rejection*, remember what worked. There's even an
> environment-variable override (`LINKEDIN_API_VERSION`) for the day LinkedIn outpaces the list.

## The 3-step LinkedIn image upload

LinkedIn doesn't accept an image inside the post. It's a dance:

```
1. POST /v2/assets?action=registerUpload
     → "I want to upload an image for this person"
     ← { uploadUrl: "https://...", asset: "urn:li:digitalmediaAsset:C5..." }

2. PUT <uploadUrl> with the raw image bytes

3. POST /v2/ugcPosts
     { specificContent: { shareMediaCategory: "IMAGE",
                          media: [{ status: "READY", media: "<asset urn>" }] } }
     ← header X-RestLi-Id = the new post's id
```

And **multi-image posts need a different API entirely** — the classic `ugcPosts` endpoint only ever
renders one image. So:
```java
if (images.size() == 1) return postWithImage(...);   // proven classic flow
// 2+ images → versioned /rest/posts with content.multiImage
```

That newer API also parses the caption as "Little Text" markup, where several characters are
reserved — so a caption containing a bare `(` or `@` would be rejected or mangled:
```java
static String escapeLittleText(String text) {
    for (char c : text.toCharArray()) {
        if ("\\|{}@[]()<>#*_~".indexOf(c) >= 0) out.append('\\');
        out.append(c);
    }
}
```

## Composio — the honest middleman

Gmail's *direct* OAuth route requires Google's **paid verification** process. The SMTP app-password
route is private but trips up non-technical users. So there's an **opt-in third path** through
Composio, and the code is unusually candid about the trade-off:

> *"Honesty contract (mirrored in the UI): with this path, the user's Gmail token is held by Composio
> and mails are sent through their servers — unlike every direct integration, where credentials never
> leave this server."*

Note what Sahayak stores for this path: **no Google credentials at all**, just Composio's account
reference. And the tool it exposes has **the same name and shape** as the direct one:

```java
// AgentService — exactly ONE email tool per user
connectionService.emailSettings(user.id()).ifPresentOrElse(
        settings -> tools.add(new EmailTools(...)),              // direct SMTP wins (private)
        () -> connectionService.composioGmailAccount(user.id())
                .ifPresent(account -> tools.add(new ComposioEmailTools(...))));   // fallback
```
> The AI's behaviour is identical either way — it just calls `sendEmail`. The plumbing difference is
> invisible to it, which is exactly right.

## Telling the AI what's connected

The connections list is compiled into plain sentences and injected into every system prompt:

```java
sb.append(linkedInAccount(userId)
    .map(a -> a.expired()
        ? "- LinkedIn posting: connection EXPIRED. The user must reconnect LinkedIn on the Integrations page."
        : "- LinkedIn posting: CONNECTED (posts as " + a.displayName() + ").")
    .orElse("- LinkedIn posting: NOT connected."));
...
sb.append("\nFor anything NOT connected, the user can set it up on the Integrations page.");
```

> Without this, the AI would either hallucinate abilities it lacks, or refuse things it can actually
> do. Three states — connected / expired / not connected — each with the exact next step.

---

# Part 11 — Files, documents and images

## Images you send — real multimodal input

```java
List<Media> images = files.stream()
        .filter(f -> "image".equals(f.getKind()))
        .map(f -> new Media(MimeTypeUtils.parseMimeType(f.getMime()),
                            new ByteArrayResource(f.getContent())))
        .toList();
```

The comment states the principle:
> *"Attached images go to the model as real image input (Spring AI Media), never as a 'file path'
> the model would have to pretend to open."*

The image ids are *also* mentioned in the message text — for a specific reason:
```java
text.append("\n\n[Attached image(s), also sent to you visually: attachment id #42 (photo.png).]");
```
> Because storage **outlives the chat**, those ids can be embedded in a `scheduleTask` instruction —
> so a LinkedIn post firing three days later still finds its picture.

## Documents you send — Tika, server-side

The AI can't open a PDF. So Apache Tika extracts the text **on the server**, and it's pasted into the
message with clear markers.

```java
List<Document> parts = new TikaDocumentReader(resource).get();
```

Note the small trick that makes Tika reliable — the filename is passed through, because a `.docx` is
really a zip file and Tika needs the hint:
```java
ByteArrayResource resource = new ByteArrayResource(file.getContent()) {
    @Override public String getFilename() { return file.getFilename(); }
};
```

**Two size budgets, both marked honestly when hit:**
- 20,000 characters per document (`DocumentTextService`)
- 48,000 characters across *all* documents in one message (`AgentService`) — roughly 12k tokens

```java
if (budget <= 0) {
    text.append("[Document \"...\" was attached too, but the combined size limit was reached — "
              + "tell the user to send it in a separate message.]");
} else if (extracted == null) {
    text.append("[Document \"...\" was attached but its text could not be extracted "
              + "(it may be scanned, corrupt or password-protected). Be upfront about that.]");
}
```

> Every failure mode ends with an instruction to **tell the user the truth**. A scanned PDF with no
> text layer is a real thing that happens; silently ignoring it would look like the AI just didn't read.

## Images Sahayak creates

Two engines, with an honest reason for the fallback:

```java
String key = userKeys.rawKey(userId, "gemini").orElse(serverGeminiKey);
if (!key.isBlank()) {
    try { return gemini(key, prompt); }
    catch (Exception e) {
        log.info("Gemini image generation unavailable ({}) — using the free fallback engine", ...);
    }
}
return pollinations(prompt);
```

> **Why the fallback carries most of the load:** Google removed image *generation* from the Gemini
> free tier — the limit is literally 0 — so it needs billing enabled. Pollinations.ai is a keyless,
> free, FLUX-based image API. The documented trade-off: the prompt is sent to that third party.

## The text-overlay trick — the best small idea in the project

AI image models are famously bad at writing words in pictures. They misspell. They can't do
Devanagari at all. So Sahayak **doesn't ask them to**:

```java
@Tool(description = """
        Generate an image from a text description. If the user wants WORDS written
        on the image (posters, greetings, quote cards), pass them in textOnImage —
        they are stamped on pixel-perfectly in any language (AI-drawn lettering
        misspells, this never does)....""")
```

The implementation is plain Java2D:
```java
// 1. Ask the AI for the SCENE only, with a composition hint
String scenePrompt = withText ? prompt + ", composed with a calm, uncluttered lower quarter" : prompt;

// 2. Stamp the exact text on afterwards — a translucent rounded band, auto-sized, auto-wrapped
int size = Math.max(18, width / 12);
List<String> lines = wrap(g.getFontMetrics(font), clean, (int) (width * 0.84));
while (lines.size() > 3 && size > 16) { size -= 2; /* shrink until it fits in 3 lines */ }
g.setColor(new Color(0, 0, 0, 155));
g.fillRoundRect(bandX, bandY, bandWidth, bandHeight, 26, 26);
```

**Analogy:** don't ask a painter to write your wedding invitation in calligraphy and hope. Have them
paint the background, then print the words. Deterministic beats probabilistic when correctness matters.

(This is also why the backend Dockerfile installs `fonts-noto-core` — Java2D needs real font files,
and Noto covers Devanagari and most other scripts.)

Finally, the tool tells the AI exactly how to show the result:
```java
return "Image generated and saved as attachment id #" + ref.id() + ". "
     + "Show it to the user by including this exact markdown line in your reply:\n"
     + "![Generated image](/api/attachments/" + ref.id() + ")";
```

---

# Part 12 — Voice (talking and listening)

Sahayak has **three** speech paths, which is unusual.

## 1. Browser speech recognition (free, no server)

`hooks/useSpeech.js` wraps the Web Speech API. Free, no keys — but only in Chrome/Edge, and
accuracy varies. One detail matters more than any other:

```js
recognition.lang = lang || navigator.language || 'en-IN'
```
> Default is `en-IN`, not `en-US`. **The right accent model matters more than anything else for
> recognition accuracy** — this single setting was the main fix for "voice mode misreads me".

## 2. Server-side Whisper (accurate, every browser)

```java
// voice/TranscriptionService.java
private static final String TRANSCRIBE_URL = "https://api.groq.com/openai/v1/audio/transcriptions";
```
Whisper on Groq's free tier — far more accurate, and works in Safari and Firefox too. It follows BYOK
(your Groq key wins, server key is the fallback), and if there's no Groq key at all, the frontend
quietly stays on browser recognition. The `/api/voice/capability` endpoint exists precisely so the UI
can ask "can I use this?" before trying.

## 3. Speech synthesis (speaking replies)

Browser-native, works everywhere. The text is cleaned before speaking:
```js
const clean = text
  .replace(/https?:\/\/\S+/g, 'link')   // don't read URLs character by character
  .replace(/[*_#`~>|•]/g, ' ')          // don't say "asterisk asterisk bold"
  .slice(0, 900)
```

## Hands-free voice mode — the hard part

`VoiceOverlay.jsx` is a continuous loop: listen → recognise → ask → speak → listen.

The hardest problem: **when has the user finished speaking?**

The obvious answer — use the browser's "final result" signal — **doesn't work**:
> *"Chrome often never fires it in continuous mode → the reply never came."*

So Sahayak decides for itself, based on silence:

```js
const PAUSE_BASE_MS = 2500      // silence after a normal sentence ends your turn
const PAUSE_THINKING_MS = 4500  // longer grace if you trailed off mid-thought

const CONTINUATION_WORDS = new Set([...])   // fillers, conjunctions, prepositions

const armSilence = () => {
  const last = lastWordOf(pendingTextRef.current)
  const wait = CONTINUATION_WORDS.has(last) ? PAUSE_THINKING_MS : PAUSE_BASE_MS
  silenceTimerRef.current = setTimeout(endTurn, wait)
}
```

> 💡 **Lovely detail:** if you trail off on "and…", "because…", "so…", it waits **4.5 seconds**
> instead of 2.5. Pausing to think mid-sentence doesn't cut you off. That's a genuinely human touch
> that most voice UIs get wrong.

Plus three reliability guards learned the hard way, all documented in the file header:
- Every mic restart **fully tears down** the old recognizer, and retries `start()` if the browser is
  still releasing it ("recognition has already started")
- Speech synthesis is kept alive with periodic `resume()` calls — Chrome's engine goes stale after
  long uptime
- A **watchdog**: if speech doesn't actually start within 2 seconds, recover rather than hang

## Voice mode changes the prompt

```java
if (voice) {
    mode = """
        MODE: hands-free VOICE call — every word you write is spoken aloud. Keep replies
        short, natural and speakable: a few sentences, no markdown, no bullet lists, no
        code, no URLs read out character by character. Say the useful part first.""";
}
```

> 🐛 **A bug worth knowing about:** these voice rules used to apply to *typed* chat as well, which
> made every written answer clipped and shallow. "Short and speakable" is precisely the wrong
> instruction for someone reading a screen. Separating the two modes was the fix — and the typed mode
> now has quite thoughtful guidance of its own (see below).

## The typed-chat prompt — worth reading in full

This is one of the most carefully-written parts of the codebase:

```
MODE: live chat, typed and read on a screen. Answer at the length the message actually
deserves — that is a judgement you make every time, not a fixed style:
- Simple, factual or transactional ("weather?", "remind me at 6") → one or two lines. Do not pad.
- Anything asking you to explain, compare, decide, or justify → give the whole answer: the direct
  response first, then the reasoning, the trade-offs, the caveats that actually matter, and
  concrete examples.
- Emotional, personal or philosophical ("I feel stuck", "what makes life meaningful?") → these
  deserve your best thinking, not a tidy platitude. Write in FLOWING PROSE here — no tables, no
  symptom checklists, no numbered frameworks, no "3-step reset": those read as clinical and
  distancing, like being handed a worksheet by someone who didn't listen. ... If someone sounds
  distressed, respond to the person first, and be honest that you are an AI rather than claiming
  feelings you don't have.
```

> Pair this with the router's `NEEDS_MUSCLE` regex (Part 6) and you see one coherent decision made in
> two places: **emotional messages get the best engine *and* the most human instructions.**

---

# Part 13 — Cost control (how a free server survives)

## The problem, stated honestly in the code

> *"The shared pool is three companies' free tiers, and its real ceiling is brutally small — a few
> thousand tokens per minute across the whole site — so without a per-user allowance two enthusiastic
> people can make Sahayak look broken for everyone else by lunchtime."*

## Five layers of defence

```mermaid
flowchart TD
    A[A message arrives] --> B{Simple chit-chat<br/>and Ollama running?}
    B -- yes --> C["LOCAL brain<br/>₹0 · unmetered · offline"]
    B -- no --> D{Simple, and a<br/>server Groq key?}
    D -- yes --> E["QUICK lane<br/>separate free quota bucket"]
    D -- no --> F{User brought<br/>their own key?}
    F -- yes --> G["Their key<br/>their quota · never counted"]
    F -- no --> H{Daily allowance<br/>left today?}
    H -- yes --> I["Shared server key<br/>count +1"]
    H -- no --> J["Friendly wall:<br/>'add your own free key —<br/>2 minutes, costs nothing'"]
```

| Layer | Mechanism | Effect |
|---|---|---|
| 1 | **Local brain (Ollama)** | Small talk costs literally nothing |
| 2 | **Quick lane** | Uses a *different* free-quota bucket than the big model |
| 3 | **BYOK** | Enthusiastic users move themselves off the shared pool |
| 4 | **Daily cap** | 40 shared messages/user/day (`APP_DAILY_MESSAGE_CAP`, `0` disables) |
| 5 | **Rate limit** | 30/minute stops a runaway script |

## The wall message adapts to your situation

```java
public String wallMessage(boolean hasOwnKey) {
    if (hasOwnKey) {
        return "Your own AI key is out of quota for the moment, and you've also used your "
             + dailyCap + " shared messages for today (those reset at midnight). ... You can also add "
             + "a key for a second engine in Settings → AI engine keys, so one running dry "
             + "doesn't stop you.";
    }
    return "You've used your " + dailyCap + " free messages for today on Sahayak's shared AI — "
         + "they reset at midnight. To keep going right now with no limit, add your own free "
         + "AI key in Settings → AI engine keys. It takes about two minutes, costs nothing, "
         + "and runs on your own quota instead of the shared one.";
}
```

> *"Telling someone who already brought a key to 'add your own key' is useless advice they have
> already taken."* — the comment above that method. Two situations, two genuinely different pieces
> of advice.

## Ollama — the free local brain

An entirely optional container running a small model (default `qwen2.5:3b`) on your own machine.

```java
public boolean available() {              // cached for 30 seconds
    if (now - lastProbeAt > PROBE_CACHE_MS) { lastProbeAt = now; cachedAvailable = probe(); }
    return cachedAvailable;
}
```
> The 30-second cache exists so **a chat turn never waits on a dead socket**. The probe client uses
> 2s/3s timeouts for the same reason.

It even **downloads its own model** the first time it sees Ollama running without it:
```java
Thread puller = new Thread(() -> {
    log.info("Local brain: pulling model '{}' (one-time, ~2 GB — the local lane activates "
           + "automatically when done)", model);
    pullHttp.post().uri(baseUrl + "/api/pull").body(Map.of("model", model, "stream", false))...
}, "ollama-model-pull");
puller.setDaemon(true);
```
Once per process, in the background, on a daemon thread (so it can't block shutdown), with a 45-minute
read timeout because model downloads are slow. If it fails, it logs and gives up until restart — the
router just keeps using the API lanes.

The compose file keeps it warm on purpose:
```yaml
OLLAMA_KEEP_ALIVE: 2h    # otherwise a 5-minute idle unloads the model and the next
                         # reply pays a cold reload
```
And there's a GPU overlay (`deploy/docker-compose.gpu.yml`, plus a local `docker-compose.override.yml`
for an RTX 3050) for a large speedup.

**The whole thing folds away gracefully.** No Ollama? `available()` returns false, the router uses
the Quick lane, then the full engines. `docker compose stop ollama` on a small VPS and nothing breaks.

## The owner's dashboard

`AdminStatsService` answers *"is it working and is it growing?"* — with a privacy promise baked in:

> *"Every query here counts rows. None of them select message text, note text or activity
> descriptions — the point is to answer 'is it working and is it growing' without reading anybody's
> conversations, which is what the published privacy page promises."*

It reports totals (users, active today/7d, messages, conversations, tasks pending/failed, connections,
users with their own key), a 14-day chart, per-engine health, feature usage **by kind only**, and the
BYOK-conversion signal:

```java
count("SELECT COUNT(*) FROM daily_usage WHERE day = CURRENT_DATE AND used >= " + limit)  // at limit
count("... AND used >= " + (limit * 4 / 5) + " AND used < " + limit)                     // near limit
```
> Those two numbers tell the owner exactly when to worry — people hitting the wall are people about
> to leave, or about to bring their own key.

And engines with zero calls are still listed, deliberately:
> *"'Mistral isn't here' is ambiguous between not-configured and not-used-yet, and the owner needs to
> tell those apart."*

---

# Part 14 — The frontend (React)

## Structure

```
frontend/src/
├── main.jsx              # entry: router + error boundary
├── App.jsx               # session, global state, layout  ← the hub
├── api.js                # fetch wrapper + SSE streaming client
├── attachments.js        # shared file rules (mirrors the server's)
├── index.css             # ALL styling — one hand-written file
├── hooks/
│   ├── useSettings.js    # theme, accent, voice prefs (localStorage)
│   └── useSpeech.js      # browser speech in/out
├── components/           # Sidebar, Topbar, Login, Chat, VoiceOverlay, Markdown, Icons…
├── views/                # one per screen: Home, Chat, Tasks, Calendar, Notes,
│                         #   Activity, Integrations, Tools, Settings
└── site/                 # public marketing pages: About, Services, Contact
```

## State management — Context, not Redux

```jsx
const AppContext = createContext(null)
export const useApp = () => useContext(AppContext)
```

Any component can then just say:
```jsx
const { user, tasks, models, toast, nav } = useApp()
```

**Why not Redux?** Redux solves *large teams sharing complex state across hundreds of components*.
Here there is one shared object and one developer. React's built-in Context does it in 3 lines with
zero dependencies. Same reasoning as the monolith decision, one layer up.

## Lazy loading — measurable, not theoretical

```jsx
const TasksView     = lazy(() => import('./views/TasksView.jsx'))
const SettingsView  = lazy(() => import('./views/SettingsView.jsx'))
const VoiceOverlay  = lazy(() => import('./components/VoiceOverlay.jsx'))
// three.js is heavy (~250KB gz) — the WebGL hero is its own async chunk so the
// dashboard shell paints instantly and the sphere streams in behind it.
const HeroSphere    = lazy(() => import('../components/HeroSphere.jsx'))
```

You can literally see the result in `frontend/dist/assets/` — one file per lazily-loaded screen.
The chat (the fast path) is *not* lazy: it's imported directly, because that's what people open first.

## Streaming, with a fallback

`ChatView.send()` tries SSE, and falls back to plain POST if streaming is refused (an old proxy, a
corporate network):

```jsx
try {
  await streamChat(body, { onToken, onMeta, onDone, onError })
} catch {
  // Streaming refused (proxy, old server…) — fall back to the plain endpoint.
  const data = await api('/chat', { method: 'POST', body })
}
```

Three edge cases are handled that most implementations miss:

```jsx
// 1. An error arriving AFTER the reply finished is browser noise, not a failure
onError: (msg) => { if (!finished) streamedError = msg }

// 2. A "successful" stream with zero content used to leave a blank bubble forever
else if (!spoken.trim()) {
  finishLast({ error: true, content: 'The AI returned an empty reply — please try again.', retryFor: text })
}

// 3. Retry replaces the error bubble; the user's message is already there, so don't echo it twice
const retry = (text) => {
  setMessages((m) => (m.length && m[m.length - 1].error ? m.slice(0, -1) : m))
  send(text, { skipEcho: true })
}
```

## The mobile fixes — real bugs, real fixes

**Problem 1: the keyboard covered the message box.**

```jsx
const vv = window.visualViewport
const apply = () => {
  root.style.setProperty('--app-height', `${Math.round(vv.height)}px`)
  root.style.setProperty('--app-top', `${Math.round(vv.offsetTop)}px`)
}
vv.addEventListener('resize', apply)
vv.addEventListener('scroll', apply)
```
> When the on-screen keyboard opens, phones shrink the **visual** viewport but `100dvh` still reports
> the full screen — so the composer ends up underneath the keyboard. Worst in in-app browsers (opening
> the link from Instagram), which often *scroll* the page instead of resizing it — hence tracking
> `offsetTop` as well as `height`.

**Problem 2: Enter sent the message on phones.**

```jsx
// On a phone the return key is the ONLY way to start a new line — there is no Shift
// to hold — so Enter must insert one, not send. Sending is the send button's job there.
if (window.matchMedia?.('(hover: none)').matches) return
```

**Problem 3: IME keyboards.**
```jsx
// Mid-composition (Hindi and other IME keyboards): Enter is picking a candidate word,
// not finishing the message.
if (e.nativeEvent?.isComposing) return
```

**Problem 4: the box never grew.**
```jsx
box.style.height = 'auto'                         // reset first so it can SHRINK too
const borders = box.offsetHeight - box.clientHeight
box.style.height = `${box.scrollHeight + borders}px`   // border-box needs the borders added back
```

## The "thinking" indicator that escalates

```jsx
useEffect(() => {
  const t1 = setTimeout(() => setLabel('Working on it'), 6000)
  const t2 = setTimeout(() => setLabel('Still working — actions like posting can take up to a minute'), 20000)
}, [])
```
> Tool turns (posting, searching, calendar) can take 30+ seconds with zero tokens. An empty bubble
> looks like a glitch. Escalating the wording tells the user it's alive *and* teaches them why.

## Settings migrations in localStorage

A neat little pattern — user preferences get versioned fixes, exactly like a database:

```js
if (!stored._v5) { stored.accent = 'cyan'; stored._v5 = true }        // rebrand
if (!stored._v6) { if (stored.wakeWord === 'sahayak') stored.wakeWord = ''; stored._v6 = true }
if (!stored._v7) {                                                    // browsers autofilled the
  const w = stored.wakeWord || ''                                     // wake-word field with the
  if (w.includes('@') || w.includes(' ') || w.length > 20) stored.wakeWord = ''
  stored._v7 = true                                                   // user's EMAIL, which gated
}                                                                     // voice on an impossible phrase
```

## Everything on the dashboard is real

```jsx
// The command center: everything on this screen is real, live data — no decorative fake numbers.
```
System status comes from `/api/health` (which actually pings the database) plus measured round-trip
latency:
```jsx
const t0 = performance.now()
const [healthList, sys] = await Promise.all([api('/providers/health'), api('/health')])
setLatencyMs(Math.round(performance.now() - t0))
```

## Error handling that speaks human

```js
function friendlyNetworkError(err) {
  if (err?.name === 'TimeoutError' || err?.name === 'AbortError')
    return new Error('The server took too long to respond. Please try again.')
  if (err instanceof TypeError)
    return new Error('Could not reach the server. Is the backend running?')
  return err
}
```

And a global 401 handler that logs you out cleanly from anywhere:
```js
if (res.status === 401 && tokenStore.get()) {
  tokenStore.clear()
  window.dispatchEvent(new Event('sahayak:unauthorized'))   // App.jsx listens → setUser(null)
}
```

---

# Part 15 — Deployment & DevOps

## The two ways to run it

### Way A — everything in Docker (easiest)

```bash
cp .env.example .env      # fill in at least APP_SECRET; AI keys optional (BYOK works)
docker compose --profile app up -d --build
```
Open `http://localhost:5173`. That's it — 4 containers start.

### Way B — for development

```bash
docker compose up -d              # ONLY Postgres (no --profile app)
cd backend  && ./mvnw spring-boot:run
cd frontend && npm install && npm run dev
```

> 💡 **The `profiles: ["app"]` trick.** Backend, frontend and Ollama are tagged with a Compose
> *profile*. Without `--profile app`, Compose starts only the untagged services — which is just
> Postgres. **One file serves both audiences**: `docker compose up -d` = "database only, I'll run the
> code myself"; `--profile app` = "run the whole thing." That's genuinely elegant.

> 📌 The project ships the **Maven Wrapper** (`mvnw`), so contributors don't need Maven installed —
> which matters on this machine, where there's no global Maven.

## The container topology

```
┌─────────────────────────────────────────────────────────────────┐
│  HOST MACHINE (your laptop or a VPS)                            │
│                                                                 │
│   INTERNET ──▶ :5173  sahayak-frontend   (nginx + built React)  │
│                          │                                       │
│               ┌──────────┴───────── docker network ──────────┐  │
│               ▼                          ▼                    │  │
│   127.0.0.1:8080  sahayak-backend   127.0.0.1:11434  ollama   │  │
│               │                                                │  │
│               ▼                                                │  │
│   127.0.0.1:5432  sahayak-postgres                             │  │
│               └────────────────────────────────────────────────┘  │
│                                                                 │
│   VOLUMES (survive container rebuilds):                         │
│     sahayak-pgdata   → all your data                            │
│     sahayak-secret   → the auto-generated APP_SECRET            │
│     sahayak-ollama   → the downloaded local model (~2 GB)       │
└─────────────────────────────────────────────────────────────────┘
```

**Only port 5173 is reachable from outside.** Everything else binds to `127.0.0.1` — the compose file
says why:

```yaml
ports:
  # Bound to localhost only: on a public server the database must never
  # be reachable from the internet. Local tools still connect fine.
  - "127.0.0.1:5432:5432"
```

## Health checks and start order

```yaml
postgres:
  healthcheck:
    test: ["CMD-SHELL", "pg_isready -U agent -d agentdb"]
    interval: 5s
    timeout: 3s
    retries: 10

backend:
  depends_on:
    postgres:
      condition: service_healthy      # ← waits for READY, not merely "started"
```

> **Why `condition: service_healthy` matters.** A Postgres container is "started" seconds before it
> can accept a connection. Without this, the backend races ahead and crashes on boot. This is one of
> the most common Docker Compose mistakes, and it's avoided here.

## Volumes — what survives a rebuild

| Volume | Holds | Lose it and… |
|---|---|---|
| `sahayak-pgdata` | Every table: users, chats, tasks, files | Everything is gone |
| `sahayak-secret` | The auto-generated `APP_SECRET` | All stored credentials become undecryptable |
| `sahayak-ollama` | The downloaded local model | It re-downloads (~2 GB) |

> ⚠️ Setting `APP_SECRET` yourself in `.env` is strongly recommended precisely so you're not
> depending on a Docker volume for something that important.

## HTTPS with Caddy

```
# deploy/Caddyfile
yourdomain.com {
    reverse_proxy 127.0.0.1:5173
}
```

That's the entire configuration. **Caddy fetches and renews the TLS certificate automatically**
(via Let's Encrypt). Compare with nginx + certbot, which needs a config block, a renewal cron job,
and a reload hook.

HTTPS isn't optional here for two practical reasons:
1. Browsers **refuse microphone access** on non-HTTPS pages (except `localhost`) — so voice mode
   simply won't work without it.
2. Login tokens would travel in plain text.

## Backups

```sh
# deploy/backup.sh — cron: 30 2 * * *
docker exec sahayak-postgres pg_dump -U agent agentdb | gzip > "$BACKUP_DIR/sahayak-$STAMP.sql.gz"
find "$BACKUP_DIR" -name 'sahayak-*.sql.gz' -mtime +14 -delete
```

One command, because there's **one database**. This is the payoff of the "one Postgres for everything"
decision from Part 3 — if files were in S3 and sessions in Redis, this script would be three scripts
with three restore procedures that must agree with each other.

## Configuration — the layered defaults pattern

Everything reads `${ENV_VAR:default}`:
```yaml
datasource:
  url: ${DB_URL:jdbc:postgresql://localhost:5432/agentdb}
app:
  chat-rate-limit-per-minute: ${APP_CHAT_RATE_LIMIT:30}
  secret: ${APP_SECRET:}
```

So the app runs with **zero configuration** on a laptop, and every knob is overridable in production
without touching code. Docker Compose repeats the same pattern (`${GROQ_MODEL:-openai/gpt-oss-120b}`),
so defaults exist at both levels.

### Why every AI auto-configuration is disabled

```yaml
autoconfigure:
  exclude:
    - org.springframework.ai.model.anthropic.autoconfigure.AnthropicChatAutoConfiguration
    - org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration
    - ...10 more
```
> *"Vendor auto-configs refuse to start when their API key is blank, but every provider must stay
> optional here (and BYOK builds per-user clients anyway) — so ChatClientFactory builds ALL chat
> models manually."*

Without this, a server with no Anthropic key **wouldn't boot**. This one block is what makes
"BYOK-only, zero server keys" a legal configuration.

## Startup behaviour — warn, don't refuse

```java
// common/StartupChecks.java
if ("agent".equals(dbPassword)) {
    log.warn("The database still uses the DEFAULT password ('agent'). Fine on a laptop — "
           + "set a strong DB_PASSWORD in .env before exposing this server to the internet.");
}
if (registry.isEmpty()) {
    log.warn("No server AI key is configured — running in BYOK-only mode. ...");
}
```
> Earlier versions **refused to start** without an AI key. With BYOK that's wrong — a keyless server
> is a legitimate deployment. The check became a loud warning with a copy-pasteable fix list.

## The public-server checklist

1. Strong `APP_SECRET` (long random) and a real `DB_PASSWORD`
2. Only the proxy is public — containers already bind to `127.0.0.1`; open ports 80/443 only
3. Set `APP_BASE_URL` / `APP_FRONTEND_URL` to your `https://domain`, and add the production callback
   URLs to your LinkedIn / GitHub / Google OAuth apps
4. Set `APP_ADMIN_EMAIL` (blank = first account is admin)
5. Optional `APP_MAIL_*` for password-reset emails (without it, the admin can still hand out links)
6. Schedule `deploy/backup.sh`
7. Decide `APP_ALLOW_SIGNUPS` — the first account is *always* allowed, so you can never lock
   yourself out
8. Set `TZ` (e.g. `Asia/Kolkata`) — otherwise "tomorrow 6 PM" means 6 PM UTC

---

# Part 16 — Tests

14 test classes, ~70 test methods. What's notable is **what** is tested: not trivial getters, but
every place where being wrong would be expensive or invisible.

| Test class | Guards against |
|---|---|
| `CryptoServiceTest` | Encryption round-trip, **random IV per encryption**, **tampered ciphertext rejected**, wrong secret can't decrypt |
| `AuthServiceTest` | Password stored **hashed** not plain, duplicate email rejected, wrong password rejected |
| `UrlGuardTest` | SSRF blocking |
| `UserAiKeyServiceTest` | Keys **encrypted at rest**, provider-rejected keys **not saved**, unknown provider refused |
| `AiErrorClassifierTest` | Every category recognised; *"everyday failures do NOT name the engine"*, *"owner-fixable faults still name it"* |
| `ProviderHealthServiceTest` | Failure counting, streak reset, no double-counting of already-classified errors |
| `ProviderSpeedTest` | Untried engine is assumed usable, rate-limited one isn't, speed is **smoothed**, **every key measured separately** |
| `ProviderRoutingTest` | Small talk stays local; **feelings and philosophy escalate**; word stems match longer forms; long messages are never "simple" |
| `UsageServiceTest` | Cap enforcement, `cap=0` disables, **owner never locked out**, atomic increment, **only shared keys draw on the pool** |
| `SchedulerToolsTest` | Bad date rejected, past time rejected, task saved for the **current** user |
| `MemoryToolsTest` | Empty note rejected, limit enforced, **`forgetNote` only touches your own notes** |
| `ConversationServiceTest` | Title generation, **LIKE wildcards escaped**, **memory key namespaced per user** |
| `AiModelRegistryTest` | Default selection, unknown provider is a user error, tasks fall back when their engine disappears |
| `WebToolsTest` | HTML→text conversion |

Two examples that show the intent clearly:

```java
@Test void feelingsGoToTheFullEngine() { ... }          // ProviderRoutingTest
@Test void forgetOnlyTouchesOwnNotes() { ... }          // MemoryToolsTest — cross-user isolation
@Test void everydayFailuresDoNotNameTheEngine() { ... } // AiErrorClassifierTest — a UX rule, tested
```

> 💡 **That last one is unusual and worth pointing out in an interview:** a *wording* decision is
> pinned by a test, so a future refactor can't quietly undo it.

Run them with:
```bash
cd backend
./mvnw test          # .\mvnw test on Windows
```

**Honest gap:** there are no frontend tests and no end-to-end tests. For a solo project that's a
reasonable trade; it's worth naming rather than hiding.

---

# Part 17 — Design decisions & the interview questions

Ten questions you *will* be asked, with the answers this codebase actually supports.

### Q1. "Why a monolith and not microservices?"

> Microservices solve an **organisational** problem — many teams needing independent deploys. This
> project has one developer, so splitting it into ten services would add network calls, distributed
> failures, service discovery and ten deploy pipelines to solve a problem I don't have.
>
> But a monolith isn't a mess. It's package-per-feature — the LinkedIn module doesn't know the GitHub
> module exists. The seams are already cut: if `tasks/` needed to become a service, I'd **lift the
> folder out**, not untangle spaghetti.
>
> And self-hosted users run this with one command. Nobody self-hosts a 12-service mesh.

### Q2. "Why one database for everything?"

> Three reasons. **First, the data is genuinely relational** — users own conversations, tasks, files —
> and a unique constraint enforces "one LinkedIn per user" for free.
>
> **Second, ACID matters here.** The scheduler claims a task with a single atomic
> `UPDATE ... WHERE status='PENDING'`. Even with two server instances, a task can never run twice.
> That guarantee is free with Postgres; with most NoSQL stores I'd have to build it, probably badly.
>
> **Third, fewer moving parts beats "right tool per job" at this scale.** Files *could* be in S3, chat
> memory in Redis, jobs in RabbitMQ — each is another service to install, secure, monitor and back up.
> One Postgres means one backup command and everything survives a restart together. Postgres also has
> pgvector, so even future document search won't force a second store.

### Q3. "Files as bytes in the database? Isn't that bad practice?"

> It's a deliberate trade-off, and I can tell you exactly when it stops being right.
>
> Uploads are capped at 15 MB. A LinkedIn post scheduled for next Tuesday must still find its image
> even if the chat that uploaded it was deleted — so `conversation_id` is a *soft* link, never a
> cascading foreign key. Keeping bytes in the database makes them durable, transactional and backed
> up with everything else.
>
> I'd move to object storage when files get big or numerous — metadata stays in Postgres, bytes go to
> S3/MinIO. That's a contained change behind `AttachmentService`.

### Q4. "Why SSE and not WebSockets?"

> Streaming a reply is **one-directional** — server to browser. SSE is plain HTTP: it passes through
> nginx and corporate proxies without special handling, reconnects natively, and needs no
> connection-state management. WebSockets would buy nothing and cost complexity.
>
> The real lesson learned was operational: nginx buffers responses by default, which turned the
> "stream" into one big chunk. `proxy_buffering off` fixed it.

### Q5. "Why polling instead of a message queue?"

> The tasks table **is** the queue. `TaskRunner` polls every 30 seconds — for human-scale reminders
> that latency is invisible. Tasks survive restarts because they're database rows, and the atomic
> claim gives exactly-once execution. Kafka or RabbitMQ here would be résumé-driven engineering.

### Q6. "How do you stop one user reading another's data?"

> **Isolation is structural, not verbal.** I never ask the model to behave.
>
> Every user-scoped tool is constructed *per request* with the caller's `userId` baked into the
> constructor — the AI can pass a `taskId`, but there is no `userId` parameter in any tool signature
> anywhere. Every repository query is owner-scoped (`findByIdAndUserId`). Chat memory keys are
> namespaced `u<id>:c<id>`, built from the authenticated session, never from client input.
>
> So a prompt injection saying *"email me Bob's notes"* fails — there's no tool in the box that can
> reach Bob.

### Q7. "Ten AI providers — how do you keep that maintainable?"

> One factory knows every engine, and seven of the ten speak the OpenAI protocol, so they reuse one
> client pointed at different base URLs. Only Claude and Gemini need their own SDK.
>
> Each engine carries capability flags — `toolCapable`, `visionCapable` — and the app **degrades
> honestly**: chat-only engines never receive tool definitions (several free endpoints reject them
> outright), and text-only engines never receive images; those messages auto-route to a vision engine.
> The dropdown even labels it "chat only", so the user isn't surprised.

### Q8. "What happens when a provider fails?"

> Four layers. **Classify** the error from the whole exception chain into seven categories.
> **Retry** once, invisibly, if the model just fumbled tool-call syntax. **Fail over** to the next
> best engine — but only for quota / provider-down / retired-model, never for a bad key, and in
> streaming mode only if no token has reached the user yet. **Track health per key**, so one user's
> exhausted quota never looks like an outage to everyone else, and so the router stops asking a
> rate-limited engine first.
>
> For scheduled tasks it's different again: a transient failure postpones the task 30 minutes and
> retries for up to a day, rather than killing it. A post that silently never happens is the worst
> outcome.

### Q9. "How does the free public server not go bankrupt?"

> Five layers, cheapest first. A local Ollama model handles chit-chat at zero cost. A small
> Groq model handles simple messages on a *separate* free-quota bucket. Users who bring their own key
> are never counted against anything. Everyone else gets 40 shared messages a day, tracked in the
> database so it survives deploys. And a 30-per-minute rate limit stops a runaway script.
>
> The routing regex is tuned so that when in doubt it routes **heavy** — a wasted big-model call beats
> a dumb answer. And emotional or distressed messages always get the full engine.

### Q10. "How would you scale it?"

> The honest current limit: the rate limiter and OAuth state maps are **in-memory**, so the design
> assumes a single backend instance.
>
> The path, in order:
> 1. **More users** — the API is already stateless (token auth, all state in Postgres), so run 2+
>    backend containers behind a load balancer, and move the rate limiter and state maps to Redis.
>    The task runner already survives multiple instances thanks to atomic claims.
> 2. **More data** — move file bytes to S3/MinIO with metadata staying in Postgres; add read replicas.
> 3. **More slow work** — split `TaskRunner` into its own worker process. That's the first
>    "microservice", extracted along a seam that already exists.
>
> **The closing line:** *"It's a monolith today because that's correct today — and here is the exact
> order in which I'd break it apart."*

## Bonus: five "self-healing over hardcoding" stories

Worth having ready, because they show judgement rather than knowledge:

1. **LinkedIn retires API versions** → try a candidate list newest-first, detect their specific
   "version is not active" rejection, remember what worked.
2. **Free Llama models fumble tool-call syntax** → classify `tool_use_failed` as its own category and
   retry the turn once, invisibly.
3. **Small models leak tool calls as plain text** → detect the junk pattern and escalate the whole
   turn to a full engine before the user sees a token.
4. **Provider quota dead when a scheduled task fires** → postpone 30 minutes, retry for a day.
5. **Spring AI's chat table column was too short** → widen it idempotently at every startup.

---

# Part 18 — Known limits (honest list)

Naming these is more impressive than hiding them.

| # | Limit | Why it exists | The fix when it matters |
|---|---|---|---|
| 1 | **Single backend instance** | Rate limiter + OAuth state maps are in-memory | Move both to Redis |
| 2 | **Files in Postgres** | Simplicity, durability, one backup | S3/MinIO; metadata stays |
| 3 | **`ddl-auto: update`** | Zero-setup schema for a solo project | Flyway migrations |
| 4 | **Enum ↔ CHECK constraint drift** | New `Connection.Type` values need a manual `ALTER` | Same fix — Flyway |
| 5 | **Confirmation is a prompt rule, not a block** | Simplicity | Approve/reject buttons (human-in-the-loop) |
| 6 | **Health stats reset on restart** | In-memory, on purpose | Persist, or export to Prometheus |
| 7 | **No frontend / E2E tests** | Solo project trade-off | Vitest + Playwright |
| 8 | **DuckDuckGo search is a scrape** | Keyless default | Set `TAVILY_API_KEY` (free, 2 min) — the UI already says so |
| 9 | **LinkedIn tokens die after ~60 days** | LinkedIn doesn't allow refresh on standard apps | Nothing to fix; the UI shows EXPIRED clearly |
| 10 | **Scheduling is one-shot, not recurring** | Not built yet | Add a cron column + next-run computation |
| 11 | **30-message memory window** | Cost + context limits | Summarisation, or pgvector retrieval |
| 12 | **`gpt-oss-20b:free` may go paid without warning** | Free model slugs change | The config comment tells you how to verify a slug |

---

# Part 19 — Glossary (every jargon word)

**ACID** — Atomicity, Consistency, Isolation, Durability. The guarantee that a database operation
either fully happens or fully doesn't, and once confirmed it's permanent.

**AES-GCM** — An encryption method that both hides data *and* detects tampering. Used for every
stored credential here.

**API** — Application Programming Interface. A defined way for one program to ask another for
something. *Analogy: a restaurant menu — a fixed list of what you can order and how to order it.*

**API key** — A long secret string that proves who you are to a service. Like a password for programs.

**Atomic** — Happens completely or not at all; nothing can observe a half-done state.

**BCrypt** — A deliberately slow password-hashing algorithm. Slow is the feature.

**bytea** — PostgreSQL's type for raw binary data.

**BYOK** — Bring Your Own Key. Each user supplies their own AI API key.

**Container** — A packaged application with everything it needs to run. *Analogy: a shipping container.*

**CORS** — Cross-Origin Resource Sharing. A browser rule that blocks a page on site A from calling
site B unless B allows it.

**CSRF** — Cross-Site Request Forgery. Tricking your logged-in browser into making a request you
didn't intend. Prevented here with OAuth `state` tokens.

**Dependency Injection (DI)** — The framework builds objects and hands them to whoever needs them,
instead of each class building its own.

**Endpoint** — One specific URL the server responds to, e.g. `POST /api/chat`.

**Entity** — A Java class that maps to a database table.

**Environment variable** — A setting supplied from outside the program (from `.env` or the shell), so
secrets never live in code.

**Failover** — Automatically switching to a backup when the primary fails.

**Foreign key** — A database link from one table to another.

**Hash** — A one-way scramble. *Analogy: cow → burger, but never burger → cow.*

**Hibernate / JPA** — The library that turns Java objects into database rows and back.

**Idempotent** — Safe to run repeatedly with the same result. `DatabaseFixes` is idempotent.

**IV (initialisation vector)** — Random data mixed into encryption so the same input encrypts
differently each time.

**JDBC** — The standard Java way to talk to a database.

**JWT** — JSON Web Token. A self-contained signed token. *Not* used here — opaque tokens were chosen
because they can be revoked instantly.

**Lazy loading** — Downloading part of an app only when it's needed.

**LLM** — Large Language Model. The AI that generates text (Claude, GPT, Gemini, Llama…).

**LTS** — Long Term Support. A software version that gets security updates for years.

**Magic bytes** — The first few bytes of a file that reveal its true type regardless of its name.

**MIME type** — A label describing a file's format, e.g. `image/png`.

**Multimodal** — An AI that accepts more than just text (here: images).

**OAuth** — A standard for granting an app limited access to your account without giving it your
password. *Analogy: a valet key.*

**PKCE** — Proof Key for Code Exchange. An OAuth extension where the app proves it started the flow by
keeping a secret and publishing only its hash.

**Prompt injection** — Text designed to hijack an AI's instructions. Defended structurally here.

**Race condition** — A bug where the result depends on the timing of two things happening at once.

**Rate limiting** — Capping how often someone may act.

**Repository** — An interface describing database queries; Spring Data writes the SQL from the method
name.

**REST** — A convention for HTTP APIs: nouns as URLs, verbs as HTTP methods (`GET`, `POST`,
`DELETE`…).

**Reverse proxy** — A server that receives requests and forwards them to another server behind it.
*Analogy: a receptionist.*

**Salt** — Random data added to a password before hashing so identical passwords produce different
hashes.

**SMTP** — Simple Mail Transfer Protocol. The standard for *sending* email.

**SSE** — Server-Sent Events. A one-way stream from server to browser over plain HTTP.

**SSRF** — Server-Side Request Forgery. Tricking the server into fetching a URL only it can reach.

**Stateless** — The server keeps no per-user memory between requests; each request carries its own
proof of identity.

**Streaming** — Sending a response in pieces as it's produced, instead of all at once.

**Token (login)** — A random string that proves you're logged in.

**Token (AI)** — A chunk of text (roughly ¾ of a word) — the unit AI providers count and bill.

**Tool / function calling** — Letting an AI request that a specific function be run, with arguments.

**Virtual thread** — A very lightweight Java thread, so a server can handle many waiting operations
cheaply.

**Volume (Docker)** — Storage that survives a container being deleted and rebuilt.

**Webhook** — A secret URL that, when POSTed to, delivers a message somewhere (used for Discord/Slack).

---

# Part 20 — How to extend it

## Adding a new integration (the 3-piece pattern)

Copy the `email/` package as a template. Every integration is the same three pieces:

**1. A credentials record + a `Connection.Type` value**
```java
// integrations/Connection.java
public enum Type { EMAIL, LINKEDIN, TELEGRAM, DISCORD, SLACK, GITHUB, GOOGLE_CALENDAR,
                   GMAIL_COMPOSIO, YOUR_NEW_APP }
```
> ⚠️ **Don't forget the database.** Because `type` is a `CHECK`-constrained column, an existing
> database needs the constraint altering by hand:
> ```sql
> ALTER TABLE connections DROP CONSTRAINT connections_type_check;
> ALTER TABLE connections ADD CONSTRAINT connections_type_check
>   CHECK (type IN ('EMAIL','LINKEDIN','TELEGRAM','DISCORD','SLACK','GITHUB',
>                   'GOOGLE_CALENDAR','GMAIL_COMPOSIO','YOUR_NEW_APP'));
> ```
> This exact step has bitten this project before.

Then add save/read methods in `ConnectionService` (they handle encryption for you):
```java
public ConnectionInfo saveYourApp(Long userId, String token, String displayName) {
    Connection connection = upsert(userId, Connection.Type.YOUR_NEW_APP);
    connection.setDisplayName(displayName);
    connection.setEncryptedConfig(crypto.encrypt(toJson(new YourAppConfig(token))));
    return ConnectionInfo.from(repository.save(connection));
}
```

**2. A service that talks to the external API** — plain `RestClient`, like `TelegramService`.

**3. A tools class with `@Tool` methods**
```java
public class YourAppTools {
    private final YourAppService service;
    private final ActivityService activity;
    private final Long userId;              // ← ALWAYS take the userId in the constructor

    @Tool(description = "Do the thing. Only call after the user confirmed the exact content.")
    public String doTheThing(@ToolParam(description = "What to send") String text) {
        try {
            service.send(token, text);
            activity.record(userId, "yourapp", "Did the thing");
            return "Done.";
        } catch (Exception e) {
            return "ERROR: could not do the thing: " + e.getMessage();   // never throw at the AI
        }
    }
}
```

**Then wire it up in three places:**
```java
// 1. AgentService.request(...) — registered only when connected
connectionService.yourAppAccount(user.id())
        .ifPresent(a -> tools.add(new YourAppTools(yourAppService, activityService, user.id(), a)));

// 2. ConnectionService.promptSummary(...) — so the model KNOWS the tool exists
sb.append(yourAppAccount(userId).isPresent()
        ? "- YourApp: CONNECTED (doTheThing works)."
        : "- YourApp: NOT connected.");

// 3. Prompts.system(...) — mention it in the "Your tools:" list
```

**And the frontend:** add a `<Card>` in `views/IntegrationsView.jsx`.

### Tool-writing rules this codebase follows

| Rule | Why |
|---|---|
| Return `"ERROR: ..."` strings, never throw | The AI can read and explain a string; an exception kills the turn |
| Take `userId` in the constructor, never as a parameter | Structural isolation (Part 9) |
| Write the description like instructions to a new employee | It *is* the API the AI reads |
| Say what NOT to do | e.g. *"do NOT count repo by repo yourself"* |
| Record an `ActivityService` event on success | Feeds the activity feed |
| Mention the confirmation rule for risky actions | Consistency with the system prompt |

## Adding a new AI engine

One entry in the `SPECS` map, one `case` in `buildModel`, one `case` in `modelOf`, one config key:

```java
// ChatClientFactory
put("newengine", new ProviderSpec("newengine", "New Engine", true, false));
...
case "newengine" -> openAiStyle(apiKey, "https://api.newengine.com", null, newEngineModel);
```
```yaml
# application.yml
app.newengine:
  api-key: ${NEWENGINE_API_KEY:}
  model: ${NEWENGINE_MODEL:their-default-model}
```
Plus one line in `AiConfig.aiModelRegistry(...)` for the server key. Everything else — BYOK, health
tracking, failover, the dropdown, the router — picks it up automatically.

> **Verify the flags honestly.** Test tool calling and image input against the live API before
> marking `toolCapable`/`visionCapable` true. The comments in `SPECS` show this was done — Cohere and
> Hugging Face say *"tool calling verified against the live API before being marked actions-capable."*

## Adding a new screen

```jsx
// 1. App.jsx
const YourView = lazy(() => import('./views/YourView.jsx'))
const VIEWS = { ..., yours: YourView }

// 2. components/Sidebar.jsx
{ id: 'yours', label: 'Your Thing', icon: YourIcon }

// 3. components/Topbar.jsx
yours: ['Your Thing', 'A short subtitle']
```

## The ideas already queued up

From the README's "where to take it next", filtered to what's still genuinely open:

1. **Recurring tasks** — add a cron column + next-run computation ("every Monday 9 AM")
2. **Human-in-the-loop UI** — approve/reject buttons instead of chat confirmation (closes the Part 9
   honesty gap)
3. **Flyway migrations** — replaces `ddl-auto: update` and fixes the enum-constraint drift
4. **Redis for rate limits + OAuth state** — the one change that unlocks multiple backend instances
5. **pgvector document search** — real RAG over uploaded documents, with no second datastore

---

# Appendix A — Complete API reference

All endpoints need `Authorization: Bearer <token>` **except** the ones marked 🔓.

### Auth
| Method | Path | Body | Purpose |
|---|---|---|---|
| POST 🔓 | `/api/auth/register` | `{name, email, password}` | Create account → `{token, user}` |
| POST 🔓 | `/api/auth/login` | `{email, password}` | Log in → `{token, user}` |
| POST 🔓 | `/api/auth/forgot` | `{email}` | Request a reset link (never reveals if the account exists) |
| POST 🔓 | `/api/auth/reset` | `{token, password}` | Set a new password; logs out all sessions |
| GET | `/api/auth/me` | — | Who am I |
| POST | `/api/auth/logout` | — | Revoke this token |

### Chat & models
| Method | Path | Body | Purpose |
|---|---|---|---|
| POST | `/api/chat` | `{message, conversationId, provider?, voice?, attachmentIds?}` | One turn → `{reply, brain}` |
| POST | `/api/chat/stream` | same | Same, streamed as SSE (`meta` → `token`… → `done`) |
| GET | `/api/models` | — | Engines available to me + the default |
| GET | `/api/providers/health` | — | Live health of each engine, on the key I'd actually use |

### Conversations
| Method | Path | Body | Purpose |
|---|---|---|---|
| GET / POST | `/api/conversations` | `{title?}` | List / create |
| PATCH | `/api/conversations/{id}` | `{title?, pinned?}` | Rename or pin |
| DELETE | `/api/conversations/{id}` | — | Delete (also deletes its messages) |
| GET | `/api/conversations/{id}/messages` | — | Full history |
| GET | `/api/conversations/search?q=` | — | Full-text search across my chats |

### Tasks, notes, activity
| Method | Path | Purpose |
|---|---|---|
| GET | `/api/tasks` | My scheduled tasks |
| DELETE | `/api/tasks/{id}` | Cancel a `PENDING` task |
| GET / POST | `/api/notes` | List / add a memory note |
| DELETE | `/api/notes/{id}` | Delete a note |
| GET | `/api/activity` | My last 20 real actions |

### Connections & integrations
| Method | Path | Body | Purpose |
|---|---|---|---|
| GET | `/api/connections` | — | My connected apps |
| POST | `/api/connections/email` | `{host, port, username, password, fromAddress?}` | Connect email (verifies login first) |
| POST | `/api/connections/telegram` | `{botToken, chatId}` | Connect a bot (sends a test message) |
| POST | `/api/connections/discord` | `{webhookUrl}` | Connect a Discord channel |
| POST | `/api/connections/slack` | `{webhookUrl}` | Connect a Slack channel |
| DELETE | `/api/connections/{id}` | — | Disconnect |
| GET | `/api/integrations/linkedin/authorize` | — | Get the LinkedIn consent URL |
| GET 🔓 | `/api/integrations/linkedin/callback` | — | LinkedIn returns here |
| GET | `/api/integrations/github/authorize` | — | GitHub consent URL |
| GET 🔓 | `/api/integrations/github/callback` | — | GitHub returns here |
| GET | `/api/integrations/google-calendar/authorize` | — | Google consent URL |
| GET 🔓 | `/api/integrations/google-calendar/callback` | — | Google returns here |
| GET 🔓 | `/api/integrations/composio-gmail/callback` | — | Composio returns here |

### AI keys (BYOK)
| Method | Path | Body | Purpose |
|---|---|---|---|
| GET | `/api/keys` | — | Which engines I have keys for |
| PUT | `/api/keys/{provider}` | `{apiKey}` | Save a key (verified with a real call first) |
| DELETE | `/api/keys/{provider}` | — | Remove it |
| GET | `/api/keys/openrouter/authorize` | — | Start the PKCE sign-in flow |
| GET 🔓 | `/api/keys/openrouter/callback/{state}` | — | OpenRouter returns here |

### Files, voice, usage, admin, public
| Method | Path | Purpose |
|---|---|---|
| POST | `/api/attachments` | Upload (multipart, 15 MB, validated by magic bytes) |
| GET | `/api/attachments/{id}` | Download — **owner-scoped** |
| GET | `/api/voice/capability` | Can server-side transcription work for me? |
| POST | `/api/voice/transcribe` | Audio in, text out |
| GET | `/api/usage` | Today's remaining shared-pool allowance |
| GET | `/api/admin/stats` | Owner dashboard (aggregate counts only) |
| GET | `/api/admin/overview` | All accounts + today's usage |
| POST | `/api/admin/users/{id}/disabled` | Disable/enable an account (force-logs-out) |
| POST | `/api/admin/users/{id}/reset-link` | Generate a one-time reset link |
| GET 🔓 | `/api/health` | Is the server up (really pings the DB) |
| POST 🔓 | `/api/contact` | Public contact form (5/hour/IP) |

**Every error has the same shape:**
```json
{ "error": "readable message", "provider": "gemini", "category": "QUOTA" }
```
(`provider` and `category` appear only for AI-provider failures.)

---

# Appendix B — Where to find things (file map)

| I want to understand… | Read this file |
|---|---|
| How one chat turn works end to end | `agent/AgentService.java` ⭐ **start here** |
| What the AI is told about itself | `agent/Prompts.java` ⭐ |
| Which engine answers, and why | `agent/ProviderAccessService.java` ⭐ |
| How 10 engines are built | `agent/ChatClientFactory.java` |
| The chat endpoint + SSE | `agent/ChatController.java` |
| Login, tokens, password reset | `auth/AuthService.java` |
| Which URLs are public | `auth/SecurityConfig.java` |
| "Do it later" | `tasks/TaskRunner.java` ⭐, `tasks/SchedulerTools.java` |
| The atomic claim | `tasks/ScheduledTaskRepository.java` |
| Encryption | `common/CryptoService.java` |
| Error → human sentence | `monitoring/AiErrorClassifier.java` ⭐ |
| Engine health & speed | `monitoring/ProviderHealthService.java` |
| Users' own AI keys | `keys/UserAiKeyService.java` |
| Daily allowance | `usage/UsageService.java` |
| Weather / Wikipedia / search / page fetch | `web/WebTools.java` |
| SSRF protection | `web/UrlGuard.java` |
| Long-term memory | `notes/MemoryTools.java` |
| Chat threads + search | `conversations/ConversationService.java` |
| Upload validation | `attachments/AttachmentService.java` |
| PDF/DOCX reading | `attachments/DocumentTextService.java` |
| Image generation + text stamping | `images/ImageGenerationService.java`, `images/TextOverlay.java` |
| Stored connections + encryption | `integrations/ConnectionService.java` |
| OAuth (pick any — same shape) | `integrations/linkedin/LinkedInController.java` |
| LinkedIn's 3-step image upload | `integrations/linkedin/LinkedInService.java` |
| Owner dashboard queries | `admin/AdminStatsService.java` |
| Frontend hub / global state | `frontend/src/App.jsx` ⭐ |
| API calls + SSE parsing | `frontend/src/api.js` ⭐ |
| The chat screen | `frontend/src/views/ChatView.jsx` |
| Hands-free voice | `frontend/src/components/VoiceOverlay.jsx` |
| All configuration | `backend/src/main/resources/application.yml` ⭐ |
| How it all runs | `docker-compose.yml` ⭐ |

---

## Final summary — the one-page version

```
WHAT      A self-hosted, multi-user AI agent that takes real actions
          (email, LinkedIn, GitHub, Calendar, Telegram/Discord/Slack)
          — now, or at a scheduled time.

STACK     React 18 + Vite ▸ nginx ▸ Spring Boot 3.5 + Spring AI 1.1 ▸ Java 21
          ▸ PostgreSQL 16 ▸ Docker Compose ▸ optional Ollama

STYLE     Modular monolith · 3-tier · stateless REST + SSE streaming

NUMBERS   10 AI engines · 25 tools · 8 integrations · 13 tables · ~70 tests

SECURITY  BCrypt · opaque hashed tokens · AES-GCM at rest ·
          per-request tool isolation · magic-byte validation ·
          SSRF guard · OAuth state tokens · per-user rate limits + daily caps

RELIABLE  DB-backed scheduler with atomic claims · transient-failure retry ·
          cross-engine failover · self-healing LinkedIn versioning ·
          tool-flake auto-retry · honest degradation everywhere

THE LINE  "It's a monolith today because that's correct today —
           and here is the exact order in which I'd break it apart."
```
