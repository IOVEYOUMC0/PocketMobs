# PocketMobs

[中文安装与升级指南](docs/guide-zh.md) · [兼容性与审查记录](docs/compatibility.md) · [Integration tests](src/it/README.md)

PocketMobs lets players throw configurable balls to catch and release mobs on
Paper and Folia. Captures preserve villager trades, equipment, inventories,
tame owners, variants, names, potion effects and persistent plugin data.
You can store the mob in the item or keep its data on the server.

## Install 2.2.0

[Download the plugin and checksums](https://github.com/IOVEYOUMC0/PocketMobs/releases/tag/v2.2.0)

1. Stop the server and back up the worlds, player data and `plugins/PocketMobs/`.
2. Put **one** copy of the packaged `PocketMobs-2.2.0.jar` into `plugins/`. Remove the
   older PocketMobs JAR. Keep your existing configuration and ball IDs.
3. Start the server, check the log for the number of loaded balls and run
   `/pocketmob recipes`. Try `/pocketmob get farm_ball 5` as an operator.

| Target server series | Java runtime |
| --- | --- |
| Paper 1.21.5–1.21.11 | Java 21 |
| Folia 1.21.5, 1.21.6, 1.21.8, 1.21.11 | Java 21 |
| Paper 26.1.1, 26.1.2, 26.2, 26.3, 26.4, 26.4.1 | Java 25 |
| Folia 26.1.2, 26.2, 26.3 | Java 25 |

The UUID build completed all five server phases on Paper 1.21.5–1.21.9,
26.4 and 26.4.1, and Folia 1.21.5, 1.21.8 and 26.3. Paper 1.21.10 and
1.21.11 completed the entity phase. The other targets have API linkage
checks only for this build.

See the [exact build matrix](docs/compatibility.md) for tested versions and
release channels. The plugin uses Paper APIs. Spigot, CraftBukkit, and Folia
26.4 have no test coverage here. A client mod and resource pack are optional.
Vault and a Vault-compatible economy provider are needed only for purchases.

## Play

- Hold a ball in the **main hand**. From outside normal interaction range, aim at
  a mob and right-click to throw. A filled ball releases its mob when thrown at
  a clear spot. Vanilla interactions can take priority when clicking a mob directly
  with an empty ball.
- The default farm ball has four uses and a 60% capture chance. A successful final
  use still lets you release the mob. The ball is consumed on that release.
- By default the plugin returns balls to your inventory on capture, release
  or a missed throw. The two `return-to-inventory` settings can switch delivery
  to a drop at the impact point. The default release restores full health. A failed release keeps the filled ball.
- The default pack contains ten active ball types. Set `logic.craft.enabled` to
  `true` to activate the farm ball recipe. Crafting, purchases and automated
  release are off by default.
- The Ender Dragon, Wither, Elder Guardian, Ravager and Warden are always excluded.
  Capture also requires a live, persistent mob with AI that is visible and vulnerable.

## Commands and permissions

The main command is `/pocketmob`. Aliases are `/pocketmobs`, `/pmob` and `/pmobs`.

| Command or action | Permission | Default |
| --- | --- | --- |
| `/pocketmob recipes` | `pocketmob.user.recipes` | Everyone |
| Catch / release | `pocketmob.user.catch` / `pocketmob.user.release` | Everyone |
| Craft / buy a ball | `pocketmob.user.craft.<id>` / `pocketmob.user.buy.<id>` | Everyone |
| `/pocketmob get <id> [1-64]` | `pocketmob.admin.get` | Operator |
| `/pocketmob give <online-player> <id> [1-64]` | `pocketmob.admin.give` | Operator |
| `/pocketmob reload` | `pocketmob.admin.reload` | Operator |
| `/pocketmob debug` | `pocketmob.admin.debug` | Operator |

## Configuration and upgrades

- [config.yml](src/main/resources/config.yml) controls language, allowed worlds,
  crafting, purchases, delivery, miss cost, health, UUID handling and effects.
  Set `lang: en` for English. The bundled default is Chinese.
  Configure `world-filter.whitelist` and `world-filter.blacklist`. The blacklist
  wins. Disable both to allow all worlds. An enabled empty whitelist denies all
  worlds. Legacy top-level `worlds: []` migrates with the whitelist disabled.
- [balls.yml](src/main/resources/balls.yml) contains a disabled example with
  all the common options. Use the same ID for existing balls after upgrading.
  Empty balls use `lore`. Balls with embedded mob data use `filled-lore`. Migration adds
  missing description templates to existing built-in IDs only.
  Blacklists take precedence over positive rules. The category names are
  `ALL_MOBS`, `ALL_ANIMALS`, `ALL_MONSTERS`, `ALL_FISH` and `ALL_WATER_MOBS`.
- Config changes take effect with `/pocketmob reload`. A malformed YAML file or
  invalid core rule leaves the last working configuration active. Individual bad
  recipes are skipped with a warning.
- For purchases, enable `logic.buy.enabled` and the ball's `buy.enabled`, set a
  positive price and an amount from 1 to 64. Use a region-safe provider on Folia.
- New captures store versioned compressed entity bytes. The compressed payload
  plus display details is limited to 128 KiB. The NBT reader has a 1 MiB budget.
  The 2.0 SNBT reader accepts up to 1 MiB of legacy data. Tested 1.21.4 balls
  are upgraded on release. Preserve backups before upgrading. Newer entity data
  cannot be downgraded. Passenger relationships and third-party databases are
  outside the saved mob.
- A normal shutdown writes undelivered throws to `pending-returns.yml`. Keep
  that file with the plugin's data until delivery. A forced process exit or a
  storage failure cannot be recovered reliably by this mechanism.

## Keep captured mobs on the server

By default, `storage.mode` is `item` and the filled ball carries the mob data.
To store new captures on disk, edit the top-level `storage` section in
`plugins/PocketMobs/config.yml` and run `/pocketmob reload`.

```yaml
storage:
  mode: server
```

In `server` mode the ball references the mob by a random record UUID.
The client sees a generic description from `server-ball-lore`. The mob's name,
stats and entity data stay on the server. This UUID is independent of
`keep-entity-uuid`, which controls the UUID of the released entity.
Changing modes only affects new captures. Existing balls keep their format
and still work in either mode if their records are available.

- **One successful release per record.** Copies of a ball share one UUID.
  A blocked or cancelled release keeps the ball and lets you try again.
  Missing or damaged records prevent release. Keep the ball for investigation.
- **Use writable local storage** that supports atomic renames. Each capture
  must fit both the 128 KiB entity limit and the 256 KiB record payload limit.
  If the record cannot be saved, the mob stays in the world.
  Capture and release use synchronous file operations on the owning region.
  Measure tick times on your storage before enabling this on a busy server.
- **Back up together.** Stop the server and back up the worlds, player data
  and all of `plugins/PocketMobs/`, including `mobs/` and any
  `pending-returns.yml`. Restore the same snapshot together. Moving just the
  item to another server leaves its record behind. Do not share the directory
  between running server processes.
- **Keep the records.** The plugin temporarily changes a `.mob` file to
  `.claim` during release. A leftover `.claim` may mean the mob already
  spawned. The plugin does not replay it on startup. Check the logs and world
  before attempting recovery. Lost or destroyed balls can leave orphaned
  `.mob` files. The plugin does not expire them, since a ball may still be
  in a container or an offline player's inventory.

### Integrating a custom release

Use `Ball.is(item)` and `Ball.hasMob(item)` to identify a ball without disk
access. When handling a release, resolve a single ball with `Ball.resolve(item)`.
Keep the original item if resolution or `contents.mob()` returns `null`.
Prepare `contents.emptyAfterRelease()` **before** spawning. It can be `null`
when no uses remain. Only deliver that result if the spawn succeeds. A
successful release consumes the server record, so a later call to
`Ball.removeMob(item)` cannot reconstruct the empty ball.

## Protection hooks

The two settings under `logic.catch-protection` default to protecting other
players’ tamed or leashed animals and MyPet-managed entities. PocketMobs also
checks Dominion and PerfectSelfWorld for player throws when installed. Test
your exact plugin versions on a copy of the server. If a protected operation
cannot be checked due to an API error, the ball is returned and a warning logged.


Listen for the cancellable Bukkit events in
[`dev.lone.pocketmobs.utils.ProtectionUtils`](src/main/java/dev/lone/pocketmobs/utils/ProtectionUtils.java).

| Event | Information available before the operation |
| --- | --- |
| `MobCatchEvent` | Player, target entity, location |
| `MobReleaseEvent` | Player and intended location |
| `MobDispenseEvent` | Dropper or dispenser block and intended location |

Additional protection systems can register listeners for these events. A cancelled
`CreatureSpawnEvent` also prevents release. For automatic release, the target
is the block above the source. There is no player to check for that operation.
Leave it disabled or register a `MobDispenseEvent` listener for protected areas.

## Build

Use JDK 21 and Maven 3.9. Check the Java version reported by `mvn -v` before building.

```sh
mvn clean package
```

Install **`target/PocketMobs.jar`**. The `original-` file created by Maven Shade
lacks the bundled NBT reader. See the [test instructions](src/it/README.md)
for real server and restart checks. Test plugins are built separately.

## Attribution and license

This is a rebuild of [PocketMobs by LoneDev](https://github.com/JavaPlugins/PocketMobs),
originally for Minecraft 1.16.5, maintained by
[HuiDu_OwO (IOVEYOUMC0)](https://github.com/IOVEYOUMC0).
Original work © LoneDev. Modifications © HuiDu_OwO.

Released under the [GNU General Public License v3.0](LICENSE). Preserve attribution,
mark changes and provide corresponding source when redistributing under the GPL.
The JAR includes the MIT notices for the relocated Kyori Adventure NBT and
Examination libraries under `META-INF/`.

[Original issue tracker](https://github.com/PluginBugs/Issues-PocketMobs/issues)
