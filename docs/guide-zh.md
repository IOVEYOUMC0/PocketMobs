# PocketMobs 2.2.0 安装与升级

[项目首页](../README.md) · [逐版本测试与审查记录](compatibility.md) · [测试复现](../src/it/README.md)

## 选择运行环境

| 服务端 | 目标版本 | 运行时 |
| --- | --- | --- |
| Paper | 1.21.5、1.21.6、1.21.7、1.21.8、1.21.9、1.21.10、1.21.11 | Java 21 |
| Paper | 26.1.1、26.1.2、26.2、26.3、26.4、26.4.1 | Java 25 |
| Folia | 1.21.5、1.21.6、1.21.8、1.21.11 | Java 21 |
| Folia | 26.1.2、26.2、26.3 | Java 25 |

上述环境使用同一个 JAR，已检查 20 组 API 引用。本版完整实服测试覆盖 Paper 1.21.5 至 1.21.9、26.4、26.4.1 和 Folia 1.21.5、1.21.8、26.3。Paper 1.21.10、1.21.11 另完成实体阶段。其余目标版本尚未完成本版实服回归。Paper 26.4 #71 的发布通道为 ALPHA。Folia 26.4 没有本次可验证的构建。使用第三方分支前请先在副本上确认插件能加载、投掷、返还和恢复原有满球。

## 先在测试服试用

1. 停服，备份世界、玩家数据及 `plugins/PocketMobs/`。请在副本上先试一颗原有的满球。
2. 从 `plugins/` 移走旧版插件，只放一份完整的 `PocketMobs.jar`。使用发布目录中的 `PocketMobs-2.2.0.jar` 也可以，两者内容相同。不要安装 Maven 产生的 `original-PocketMobs.jar`。
3. 按上表设置服务器启动时的 Java 版本。需要核验文件时，在发布目录中执行 `Get-FileHash -Algorithm SHA256 -LiteralPath .\PocketMobs-2.2.0.jar`，与随附的 `.sha256` 文件比对。
4. 启动后查看控制台。新配置默认启用 10 种球。若世界名经过修改，先把实际名称加入 `config.yml` 的 `world-filter.whitelist.worlds`，再执行 `/pocketmob reload`。
5. 用管理员账号执行 `/pocketmob get farm_ball 5`。主手拿球，站在普通交互距离以外瞄准猪、牛、鸡、羊或兔子，右键投掷。农场球默认捕捉率为 60%，有 4 次机会。
6. 用捕捉成功后返还到背包的满球，朝有足够空间的地面投掷。默认会在命中处生成满血生物并把空球放回背包。若捕捉已用掉最后一次耐久，成功释放后该球自然消耗。

全局合成默认关闭。在 `config.yml` 中将 `logic.craft.enabled` 设为 `true` 并重载后，就可以使用农场球配方。配方用 4 个小麦和 1 个鸡蛋。鸡蛋放工作台正中，小麦放在它的上下左右，四角留空。默认材质是自带纹理的玩家头颅。原版客户端可以连接。自定义模型的外观需要相应资源包。没有 Vault 也可正常捕捉、释放和合成。

## 命令与权限

命令别名为 `/pmob`、`/pmobs`、`/pocketmobs`。数量范围为 1 至 64。

| 操作 | 权限 | 默认 |
| --- | --- | --- |
| `/pocketmob recipes` 查看球、配方和商店 | `pocketmob.user.recipes` | 全员 |
| 捕捉 | `pocketmob.user.catch` | 全员 |
| 释放 | `pocketmob.user.release` | 全员 |
| 合成农场球等 | `pocketmob.user.craft.<球ID>` | 全员 |
| 购买指定球 | `pocketmob.user.buy.<球ID>` | 全员 |
| `/pocketmob get <球ID> [数量]` | `pocketmob.admin.get` | OP |
| `/pocketmob give <在线玩家> <球ID> [数量]` | `pocketmob.admin.give` | OP |
| `/pocketmob reload` 重载配置、球和语言 | `pocketmob.admin.reload` | OP |
| `/pocketmob debug` 向控制台输出手中物品摘要 | `pocketmob.admin.debug` | OP |

按球注册的权限使用实际 ID，例如 `pocketmob.user.craft.farm_ball`。控制台可执行 `give` 和 `reload`。商店要求玩家同时拥有菜单权限和对应的购买权限。

## 常用设置

默认配置见 [config.yml](../src/main/resources/config.yml)。首次运行后修改服务端生成的文件即可。

| 配置路径 | 默认值 | 含义 |
| --- | --- | --- |
| `lang` | `zh` | 内置 `zh` 和 `en`，也可使用自定义语言文件名 |
| `storage.mode` | `item` | `item` 将生物数据写进球内，`server` 将数据存到服务端，用 UUID 关联满球 |
| `world-filter.whitelist` | 开启，三个原版世界名 | 在 `worlds` 中填写允许投掷、合成和自动释放的世界。开启时空列表禁止所有世界 |
| `world-filter.blacklist` | 关闭，空列表 | 开启后拒绝列表中的世界。黑名单优先，两个开关都关时不限制世界 |
| `logic.catch-protection.block-other-players-pets` | `true` | 保护其他玩家驯服或用拴绳牵住的生物 |
| `logic.catch-protection.block-pet-plugin-pets` | `true` | 阻止捕捉 MyPet 管理的宠物，包括自己的宠物 |
| `logic.craft.enabled` | `false` | 开启后注册各球已启用的配方。内置球仅农场球开启单球配方 |
| `logic.buy.enabled` | `false` | 启用 Vault 购买入口，还需单球开启购买 |
| `keep-entity-uuid` | `false` | 默认重新生成 UUID。开启后尝试保留原 UUID，已加载实体占用时拒绝释放 |

以下选项位于 `logic.ball-behaviour` 下。

| 选项 | 默认值 | 行为 |
| --- | --- | --- |
| `return-to-inventory.on-catch-mob` | `true` | 成功捕捉或未命中时返还背包，关闭后在命中处掉落 |
| `return-to-inventory.on-free-mob` | `true` | 释放后直接返还有耐久的空球，关闭后在命中处掉落 |
| `restore-full-health.on-free-mob` | `true` | 释放时恢复至最大生命值 |
| `reduce-usages.miss-target` | `true` | 空球没打中生物时扣一次耐久 |
| `dropper-spawns-mob` | `false` | 投掷器、发射器触发时在方块上方释放满球中的生物 |

背包返还时若空间已满，会尝试在玩家身边掉落带拾取归属的球。如果掉落也被拦截，插件会保留待返还记录，并在有机会时重试。正常停服时未结算的球会写入 `pending-returns.yml`，下次登录时继续发放。请保留这个文件，避免在服务器运行期间用旧备份覆盖它。进程被强行结束、断电、磁盘故障或外部插件回档可能造成状态不一致。

## 将生物数据保存在服务端

在 `plugins/PocketMobs/config.yml` 顶层找到 `storage`，把 `mode` 改成 `server`。旧配置没有该节点时，补上下面两行，然后执行 `/pocketmob reload`。

```yaml
storage:
  mode: server
```

此后捕捉的生物保存在 `plugins/PocketMobs/mobs/`。满球用随机生成的记录 UUID 引用生物，客户端只看到通用的满球说明。可在语言文件中修改 `server-ball-lore`。生物名称、生命值、装备和实体数据保留在服务端。记录 UUID 与 `keep-entity-uuid` 控制的生物自身 UUID 相互独立。

**切换模式只影响新捕捉。** 原来把生物数据写在物品里的球会保留这些数据。改回 `item` 后，已经使用 UUID 的球仍要读取 `mobs/`，请保留整个目录。两种球可以同时使用。仅把 UUID 球带到另一台服务器，接收方缺少对应记录就无法释放。

### 释放和重试

- 服务端在捕捉和释放时会在当前区域线程同步读写文件。建议使用本地磁盘。在繁忙服务器启用前，先用副本观察集中捕捉时的 tick 耗时。
- 服务端保存记录时会检查数据大小。压缩实体和显示字段合计上限仍为 128 KiB，写入记录的序列化内容另有 256 KiB 上限。超限或写入失败时，目标生物留在世界中，玩家拿回原球。
- 每个记录只能成功释放一次。复制同一颗满球得到的物品共用一个 UUID。任何一颗成功释放后，其他副本都不能再生成这只生物。
- 若位置不合适、保护插件拒绝或生成被取消，原满球会保留。排除原因后可以重试。若提示找不到可用的生物记录，请先保留满球并联系管理员检查日志和备份。
- 释放时，插件会暂时把对应的 `.mob` 文件改名为 `.claim`。正常失败时恢复原文件，成功后删除记录。如果异常停服或文件操作失败，可能留下 `.claim`。生物此时可能已经进入世界，重启不会自动重放该记录。请先停服备份，核对日志、玩家物品和世界中的生物。不要直接将残留文件改回 `.mob`，以免重复生成。

### 备份与维护

- 停服后一起备份世界、玩家数据和整个 `plugins/PocketMobs/`，包括 `mobs/` 及可能存在的 `pending-returns.yml`。还原时选用同一时间点的完整备份。只恢复背包可能缺少生物记录，只恢复旧记录可能让已经释放的生物再次出现。
- 一个目录仅供一个服务端进程使用。请使用可写且支持原子重命名的本地文件系统。不要让多个子服共用同一份 `mobs/`。
- 满球遗失、被销毁或被其他插件清除后，可能留下孤立的 `.mob` 文件。插件不会自动清理。请监控磁盘空间，勿仅凭文件日期判断可否删除，旧球可能还在容器、离线玩家背包或待返还队列里。

## 自定义球

在 [balls.yml](../src/main/resources/balls.yml) 的 `balls` 下面添加定义，也可以参考默认关闭的 `example_ball`。以下例子使用纸作为模型载体，允许捕捉动物，排除狼和猫。

```yaml
balls:
  meadow_ball:
    enabled: true
    display-name: "<green>草场球"
    item-material: PAPER
    custom-model-data: 718
    max-usages: 6
    catch-success: 72.5
    lore:
      - "&a{lore-usages} {usages}/{max-usages}"
      - "&7{catchable-mobs}"
    filled-lore:
      - "&a{mob-name} &7♥ {mob-life}"
      - "&f{mob-details}"
    catchable-entities: [ALL_ANIMALS]
    blacklisted-entities: [WOLF, CAT]
    buy:
      enabled: true
      amount: 3
      price: 25.0
```

- 已经有 `balls:` 根节点时，只追加 `meadow_ball:` 和其下内容。球 ID 建议使用小写英文、数字和下划线。旧球通过 ID 查找定义，删除、停用或重命名定义会让同 ID 的旧球暂时无法使用。
- `lore` 控制空球说明。`filled-lore` 适用于把生物数据写在物品里的满球，使用 UUID 的满球统一使用语言文件里的 `server-ball-lore`。
- 允许使用具体实体名，如 `PIG`、`minecraft:cow`，或分类 `ALL_MOBS`、`ALL_ANIMALS`、`ALL_MONSTERS`、`ALL_FISH`、`ALL_WATER_MOBS`。分类按 Bukkit 的生物接口判断，黑名单优先。
- 末影龙、凋灵、远古守卫者、劫掠兽和监守者始终不能捕捉。玩家、盔甲架、死亡、隐形、无敌、无 AI 或禁止保存的实体也不能捕捉。
- 概率支持 0 到 100 之间的小数。实际投掷按当前配置判定。已发球保留发行时的次数，`unlimited-usages: true` 用于新发无限球。命中允许捕捉的生物但概率判定失败时会扣一次。保护插件拒绝、实体数据写入失败和释放失败均会保留原球。
- 用 `PLAYER_HEAD` 时，`head-texture` 可使用材质哈希、Minecraft 纹理站 URL 或标准 Base64 纹理属性。内置旧版怪物球地址的拼写错误会在加载时纠正。
- 合成图案使用 `X` 表示空格。坏配方会被跳过并记录警告。YAML 无法解析、世界列表类型错误、捕捉率越界等会拒绝本次重载，运行中的旧配置继续有效。
- 购买需要 Vault 和经济服务。价格须大于 0，每次发放 1 至 64 个。背包不足时不会发起扣款。经济服务扣款期间若可用空间改变，插件将尝试退款。第三方退款失败会记录严重错误，管理员需核实交易。Folia 服还需确认所用经济插件支持区域线程。

## 数据迁移与保护插件

升级前备份配置目录。2.1.4 的 `config-version: 5`、`balls-config-version: 2` 和已有设置可继续使用。旧版顶层 `worlds` 会迁入白名单。此前列表为空或缺失的旧服会关闭白名单，保留原先允许所有世界的行为。老版 `balls.yml` 只给现存的内置球补全缺失的 `lore`、`filled-lore`，已删除的球、已改的描述和自定义捕捉规则保持不变。插件会在玩家登录、打开容器或拾取旧球时补上缺失的非斜体样式。

2.2.0 使用带 Minecraft 数据版本的压缩实体数据。新球的压缩数据和显示字段合计上限为 128 KiB，解压读取预算为 1 MiB。超过上限时捕捉不会移除目标。旧版 SNBT 的读取上限保留为 1 MiB。原版装备、背包、交易、驯服主人和实体 PDC 随生物保存。乘骑关系、外部插件数据库和其他插件保存在内存里的状态不随球移动。

已验证 2.0.0 在 Paper 1.21.4 产生的猪、马、狼和村民满球。旧数据没有版本号时，插件会识别 1.21.4 的装备格式，其余未标版本的 SNBT 按当前服务端格式解释。若旧球内没有原 UUID，就无法恢复该 UUID。新数据遵循服务端升级方向，避免将高版本满球带回较低版本。如果释放失败，先检查空间、世界边界、区块、球 ID、版本和保护规则。Folia 上可以带着球走到远处再投掷。若命中时玩家与投射物已分属不同区域，插件会返还原球。插件不会用其他生物替换不可读的数据。

玩家投掷时会检查原版宠物归属，并在安装时调用 MyPet、Dominion 和 PerfectSelfWorld。Dominion 按生物类别检查权限，在领地中释放怪物还要求是领地主人或具备对应权限的组成员。PerfectSelfWorld 使用该插件的伤害事件监听器检查权限，释放怪物还会检查家园归属或成员资格。权限检查出现接口错误时会记录警告并保留球。真实第三方版本需在测试服联调。

其他保护插件可监听 `dev.lone.pocketmobs.utils.ProtectionUtils` 内的 `MobCatchEvent`、`MobReleaseEvent` 和 `MobDispenseEvent`。这些事件可取消。自动释放只有来源方块和目标位置，不包含玩家。领地服建议保持自动释放关闭，或先对 `MobDispenseEvent` 单独接入保护逻辑。使用过旧版内部 Java 类的扩展需重新检查接口，尤其是 `Settings` 的静态字段已改为通过 `Settings.get()` 读取当前配置。

## 排查已有球

手持要检查的球执行 `/pocketmob debug`。控制台会列出材质、数量、物品存储方式（`storage`）、球 ID（`ball`）、剩余次数（`uses`）、满球标识（`filled`）和整件物品的序列化字节数（`bytes`）。空球显示 `storage=item`。`storage=server unavailable` 表示当前无法读取记录，此时无法列出球 ID 和次数。摘要不输出记录 UUID 或生物数据。

`uses=-1` 代表无限次。最后一次耐久用完后，数据完整的满球仍可释放。`filled=true` 只表明物品带有标识，不能证明对应的服务端记录仍可用。`bytes` 不包含服务端记录文件的大小，与 128 KiB 的实体数据限额采用不同的计量方式。

- 如果提示未知球类型，核对 `balls.yml` 中是否仍存在同名并启用的 ID，修复后重载。
- 如果停服后一直未返还，先备份 `pending-returns.yml`，用原玩家身份登录并预留背包空间。检查日志中的文件读写错误。不要手工复制同一条记录到运行中的服务器。
- 如需回退，停服后同时还原同一时间点的插件、插件目录、世界和玩家数据。2.0.0 和 2.1.4 无法读取 2.2.0 新生成的压缩数据。
