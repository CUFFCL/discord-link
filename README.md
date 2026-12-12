# DiscordLink

A Paper plugin that links Minecraft accounts to Discord accounts through a bot that runs inside the server. No
separate bot process, no web server.

A player runs `/link` in game and gets a short code; typing `/link <code>` in Discord connects the two accounts.
Because the code is only shown to the player who owns the Minecraft account, whoever enters it in Discord has proven
control of both.

## Features

- Linking with single-use, expiring codes; repeated wrong codes pause `/link` for that Discord user
- Verified role and a `Nick (MinecraftName)` nickname on link, removed again on unlink
- Nickname follows Minecraft name changes
- Announcements from game or Discord, as DMs to members who opted in and/or a channel post with a role ping
- Configurable welcome DM after linking
- Punishment notices by DM, triggered by staff or another plugin through `DiscordLinkAPI`
- `/profile` with Discord account, playtime, first join and Vault rank
- Bedrock players (Floodgate) are labelled as such
- SQLite out of the box, MySQL/MariaDB optional

## Requirements

- Paper 1.20.4 or newer (built against the 1.20.4 API)
- Java 17 or newer
- Optional: Vault with a permissions plugin (ranks in `/profile`), Floodgate

## Tested

Version 1.1.0 was run on Paper 1.21.11 (build 132) with Java 21: startup and shutdown, the in-game commands without
a bot token, and the SQLite database across restarts. Not yet verified for this release:

- Paper 1.20.4 to 1.21.10 and Java 17 (the plugin is compiled for them, but was not run on them)
- the Discord side against a live bot: linking, roles, nicknames, slash commands and DMs (the linking logic itself is
  covered by unit tests)
- MySQL and MariaDB

## Setup

1. Create an application at <https://discord.com/developers/applications>, add a bot and copy its token.
   No privileged gateway intents are needed.
2. Invite the bot with the `bot` and `applications.commands` scopes. If you use the verified role or nickname sync,
   give it **Manage Roles** and **Manage Nicknames**, and put its role above the verified role.
3. Download `DiscordLink-<version>.jar` from this repository's Releases page (or build it, see below), drop it into
   `plugins/`, start the server once, then fill in `plugins/DiscordLink/config.yml`:
   - `discord.bot-token` (or set the `DISCORDLINK_BOT_TOKEN` environment variable instead)
   - `discord.guild-id`
   - optionally `discord.verified-role-id`, `discord.invite-url`, the `broadcast` section and `welcome-message`
4. Restart the server. Problems in the config are listed in the console at startup.

## Commands

### In game

| Command | Permission | Description |
| --- | --- | --- |
| `/link`, `/discord link` | `discordlink.use` | Get a link code |
| `/unlink`, `/discord unlink` | `discordlink.use` | Remove your link |
| `/discord status` | `discordlink.use` | Show which Discord account you are linked to |
| `/profile [player]` (`/stats`) | `discordlink.use`, `discordlink.profile.others` | Profile of yourself or another player |
| `/discord broadcast <message>`, `/discordbroadcast <message>` | `discordlink.admin.broadcast` | Send an announcement |
| `/discord notifypunish <player> <reason>` | `discordlink.admin.punish` | DM a punishment notice |
| `/discord reload` | `discordlink.admin.reload` | Reload `config.yml` (bot and database settings need a restart) |

`discordlink.use` is granted to everyone by default, the rest to operators. `discordlink.admin` grants all staff
permissions.

### Discord

| Command | Who | Description |
| --- | --- | --- |
| `/link <code>` | everyone | Link your account |
| `/unlink` | everyone | Remove your link |
| `/status` | everyone | Show your linked Minecraft account |
| `/notifications` | everyone | Turn announcement DMs on or off |
| `/broadcast <message>` | administrators | Send an announcement |
| `/linked [member]` | Manage Server | Look up a member, or list recent links |

Discord command access can be changed per role under *Server Settings → Integrations*.

## For plugin developers

```java
boolean sent = com.cuffcl.discordlink.api.DiscordLinkAPI.notifyPunishment(playerUuid, "Spamming");
```

Returns `false` when DiscordLink is not running. The DM itself is sent asynchronously and only if the player is
linked and `punishment.dm-enabled` is true.

## Privacy

The plugin stores, per linked player: Minecraft UUID and name, Discord user id, link time and the notification
setting. Pending codes are deleted when they expire or are used. Nothing is sent anywhere except to Discord.

## Building

```
mvn package
```

The plugin jar is `target/DiscordLink-<version>.jar`.

## Upgrading from 1.0

Existing `config.yml` files keep working: renamed keys are still read, and the old placeholder values count as empty.
The database is upgraded automatically. Two behaviours changed:

- `/linked` in Discord is limited to members with *Manage Server*, and `/toggle` was removed.
- Newly linked members no longer receive announcement DMs until they run `/notifications`
  (set `broadcast.notifications-default: true` to keep the old behaviour).

## License

MIT. See [LICENSE](LICENSE). The jar bundles libraries under Apache-2.0 and LGPL-2.1; see
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
