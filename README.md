# Left4Chat

Cross-server chat, private messages, AFK tracking and Discord account linking
for the Left4Craft network. Runs on every backend Paper server and talks to the
rest of the network over Redis, so a message typed on survival appears on hub
and in Discord.

## Features

- **Network chat** — shows local chat at once, publishes it to the
  `minecraft.chat` Redis channel, and renders whatever arrives from other
  servers and the Discord bot. If Redis is down, chat still works within each
  server. Colour (`left4chat.color`) and formatting (`left4chat.format`) codes
  are permission-gated. Text from Discord is always shown literally.
- **Private messages** — `/msg` and `/reply` reach anyone on the network,
  addressed by username or nickname. `/reply` goes to the last person you
  exchanged a message with, whoever wrote it. These commands and their short
  forms (`/m`, `/t`, `/tell`, `/pm`, `/w`, `/whisper`, `/r`) take over from
  EssentialsX's.
- **`/list`** — everyone online across all servers, staff first.
- **`/game`** — the server selector menu.
- **`/afk`** — away status, shared network-wide.
- **`/discord <code>`** — links a Minecraft account to a Discord account,
  stored in PostgreSQL. If the database is down, linking stops
  working until it is back; chat does not need it.
- **Spam defence** — `/verify` opens an item-picking captcha; `/chatlock`
  restricts chat to verified players while riding out spambot waves. Other
  servers follow within five seconds.
- **Console relay** — runs commands published to
  `minecraft.console.<server-name>.in`, so the proxy and Discord bot can
  execute commands on this server. Every relayed command is logged. `restart`
  maps to `stop`, and players are moved to `fallback-server` first.
- **Votes** — Survival gives $100 for every vote that the proxy saves in
  Postgres, once the player is there. Players hear how to unlock `/craft`,
  `/enderchest`, `/nick`, more homes and more plots when they need them. After a
  death on Survival, a vote points `/back` at it if they haven't teleported since, and what
  they dropped stays for 15 minutes. The proxy counts streaks and gives the
  permissions. Until somebody has a streak, nobody hears about them.
- **Simple commands** — `/help`, `/rules`, `/vote`, `/gmc` and others that only
  show text, open a menu or run another command, listed in
  [commands.yml](src/main/resources/commands.yml).
- **Admin commands** — `/announce`, `/ggivecosmetic`, `/chatreload`.

The console relay replaces the old standalone **Left4Craft** plugin — remove
that plugin when installing Left4Chat, or every relayed command runs twice.
The simple commands replace **MyCommand**, which has to go too: while it is
installed it answers them first.

## Requirements

| | |
|---|---|
| Server | Paper 26 |
| Java | 25 |
| Required | LuckPerms, Redis, PostgreSQL |
| Optional | Nicky (nicknames), EssentialsX (votes on Survival), PlotSquared (the plot limit) |
| Replaces | Left4Craft and MyCommand (remove them) |

## Configuration

`config.yml` is generated on first start. It covers the Redis and PostgreSQL
connections, the Redis channel/key names, the `/game` menu contents and the
permission node names. What we tell players is in
[messages.yml](src/main/resources/messages.yml), inside the jar.

The Redis keys under `redis.keys` are shared with the Velocity proxy plugin
and the Discord bot. **All three have to agree**, so do not change one in
isolation.

## Database

Left4Chat owns one table, `discord_users`, and creates it if missing:

```sql
CREATE TABLE discord_users (
  uuid      UUID PRIMARY KEY,
  nick      VARCHAR(64),
  discordID BIGINT UNIQUE
)
```

The website's migrations create `votes` and `streaks`. Left4Chat only sets
`votes.paid_at`. To test that against an empty Postgres:

```sh
docker run --rm -d -e POSTGRES_PASSWORD=test -p 127.0.0.1:5433:5432 postgres:16-alpine
TEST_POSTGRES_PORT=5433 ./gradlew test
```

## Building

Needs **JDK 25** — Paper 26's API class files are major version 69, so an
older compiler cannot read them.

```sh
./gradlew build
# -> build/libs/left4chat-2.3.0.jar
```

`libs/Nicky-2.0.0.jar` is the sibling [left4craft/Nicky](https://github.com/left4craft/Nicky)
build, used at compile time only. Refresh it after changing Nicky:

```sh
gradle -p ../Nicky build && cp ../Nicky/build/libs/Nicky-*.jar libs/
```
