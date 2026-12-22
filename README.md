<p align="center">
  <img src=".github/icon.png" alt="RexDoctor logo" width="128">
</p>

# RexDoctor

Finds out what is wrong with your Minecraft server and tells you in plain words. It reads the log, crash reports, settings and plugin jars, watches what the server spends its time on, and names the plugin at fault together with what to do about it.

![A RexDoctor report](.github/report.png)

## Features

- `/doctor` gives the server a health score and a list of findings, worst first. Each one says what happens, why, and what to do
- Finds the plugin that causes lag, how many milliseconds of every tick it takes, and what it was doing: waiting for a database, making a web request, sleeping, loading chunks, saving files
- Records lag spikes in the background. When a tick takes too long, it looks at what is running, so you know the reason even if nobody was online. It does nothing while the server runs well
- Shows what the server itself is busy with: hoppers, mob pathfinding, redstone, spawning, chunk loading and more
- Explains errors in the log. The same error a thousand times is one finding with a counter
- Reads the watchdog's thread dump after a freeze and names the plugin that was stuck
- Explains crash reports, including the `hs_err_pid` files Java leaves behind. After a crash, the console and the first staff member who joins hear about it
- Explains spark profiles from a link
- Checks the plugins folder for missing dependencies, duplicates, damaged jars, plugins for other platforms and plugins that need a newer Java
- Checks settings that cost performance or are unsafe, in the old and the new Paper config layout
- Finds chunks with too many entities or hoppers, with coordinates
- Saves every checkup as a web page on your own disk. Nothing is uploaded
- Hides IP addresses and passwords it recognizes in everything it shows
- Works from a terminal too, for servers that do not start anymore

RexDoctor only reads. It never changes your settings, worlds or other plugins.

## Requirements

- Java 21
- Paper, Purpur or Folia 1.21+

On Folia, lag spikes, tick lengths and the entity count are not available. Everything else works.

## Install

1. Put the jar in `plugins/`
2. Restart
3. Run `/doctor`, best while the server is lagging

## Commands

| Command | What it does |
|---|---|
| `/doctor` | Examines everything and writes a report to `plugins/RexDoctor/reports/` |
| `/doctor lag [seconds]` | Shows what the server spends its time on |
| `/doctor spikes` | Shows recorded lag spikes and their reasons |
| `/doctor logs` | Explains the errors in the log |
| `/doctor crash` | Explains recent crashes |
| `/doctor spark <link>` | Explains a spark profile |
| `/doctor list [page]` | Shows the last findings again |
| `/doctor show <number>` | Shows one finding and what to do about it |
| `/doctor reload` | Reloads the config |

Aliases: `/rexdoctor`, `/rd`

In chat, hover over a finding to read more and click it to see what to do.

## Permissions

| Permission | What it allows |
|---|---|
| `rexdoctor.use` | Run checkups and read the results |
| `rexdoctor.notify` | Hear about lag spikes and the last crash |
| `rexdoctor.reload` | Reload the config |
| `rexdoctor.admin` | All of the above |

All of them default to op.

## When the server does not start

The same jar runs without a server. Open a terminal in the server folder:

```
java -jar plugins/RexDoctor-1.0.0.jar
```

| Option | What it does |
|---|---|
| `--logs <n>` | Read the last n log files instead of only the newest |
| `--spark <link or file>` | Also explain a spark profile |
| `--html <file>` | Write a report to this file |

## What it connects to

Nothing, unless you run `/doctor spark <link>` or use `--spark` with a link. Then it downloads that one profile from spark's storage at `spark-usercontent.lucko.me`.

## How sure it is

The doctor blames the plugin whose code was running. That is right most of the time, but not always: a plugin can be slow because another one gave it too much to do. Treat a finding as the first place to look, and send the listed methods to the author instead of a bad review.

## Building

```
mvn clean package
```

The jar is in `target/`. `mvn -Pserver-test clean test` also loads the plugin into a mocked server and needs Java 25.

## License

Licensed under the [GNU Affero General Public License v3.0](LICENSE).
