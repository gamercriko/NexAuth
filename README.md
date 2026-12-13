# NexAuth

**Secure Login. Secure Play.**
A modern, secure and lightweight authentication system for Minecraft servers.

- Version: 1.0.0
- Software: Paper / Purpur (Paper API + Adventure), Java 21+
- Bedrock: Geyser + Floodgate (verified Bedrock players join without a password)
- Storage: SQLite (automatic), passwords hashed with BCrypt (cost 12 by default)

## Build

Requires JDK 21+ and Maven.

    mvn clean package

The plugin is produced at `target/NexAuth.jar`.
No JDK handy? Push this folder to a GitHub repo - the included workflow
(`.github/workflows/build.yml`) builds the jar and attaches it as a downloadable artifact.

## Install

1. Stop the server and copy `NexAuth.jar` into `plugins/`.
2. (Bedrock) install Geyser and Floodgate as usual.
3. Start the server. `plugins/NexAuth/config.yml` and `nexauth.db` are created automatically.
4. Give admins the permissions below with LuckPerms or similar.

For cracked Java players the server must run with `online-mode=false`.
Note: `/reload` re-locks everyone online until they log in again; prefer a full restart.

## Commands

| Command | Description |
|---|---|
| `/register <password> <password>` | Register (alias `/reg`) |
| `/login <password>` | Log in (alias `/l`) |
| `/logout` | Log out and lock yourself again (Java players) |
| `/settittle <text>` | Change the title shown in every NexAuth message (alias `/settitle`) |
| `/authreload` | Reload `config.yml` |

All commands also work as `/nexauth:<command>`.

## Permissions

| Permission | Default | Description |
|---|---|---|
| `nexauth.settitle` | op | Use `/settittle` |
| `nexauth.reload` | op | Use `/authreload` |
| `nexauth.admin` | op | Includes all of the above |

## Title formatting

`/settittle &b&lNex&e&lAuth` - supports `&` colours, `&l` bold, `&o` italic, `&n` underline,
`&m` strikethrough and hex `&#RRGGBB`. The title is stored in `config.yml` and kept across restarts.
Every message uses `{title}`, so changing it updates all messages.

## Security notes

- Unauthenticated players: blindness, no movement/jumping/sprinting, no block, inventory, item, entity,
  damage, teleport or chat access, and only `/login` and `/register` are allowed.
- Wrong-password limit and authentication timeout (both configurable).
- A second connection with the name of an online player is refused (prevents kicking players on cracked servers),
  and names that differ only by letter case from a registered account are refused.
- Bedrock players are only trusted when the official Floodgate API reports them; client data is never trusted.
- Passwords never reach chat. `/login` and `/register` lines are filtered from the server log (best effort,
  using a Log4j filter; a warning is printed on startup if it cannot be installed).
- All database access and password hashing run off the main thread.
