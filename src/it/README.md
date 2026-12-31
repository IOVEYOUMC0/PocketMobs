# PocketMobs 服务端集成测试

`src/it/` 里的代码只用于临时测试服。Maven 的正式构建不打包测试插件、经济替身、客户端和样本。测试会修改方块、生成实体、切换配置并停服，请通过下面的运行器启动。不要把探针或测试用的 `Vault.jar` 安装到实际服务器。

## 准备

在仓库根目录使用 JDK 21、Maven 3.9 和 Python 3.11 或更高版本。Python 脚本只用标准库。

```powershell
mvn -B clean package dependency:build-classpath "-Dmdep.outputFile=target/it-classpath.txt"
python -B src/it/verify_jar.py
```

第二条命令检查完整 JAR 的清单、版本、字节码、资源、隔离的 Kyori 库和许可文件。它也会检查是否混入测试类或其他服务器依赖，并打印 SHA-256。

准备一份已有的、已接受条款的测试服 `eula.txt` 和本地官方 Paperclip 服务端 JAR。用于运行 1.21.x 和 26.x 的 JDK 可以通过 `JAVA21_HOME` 与 `JAVA25_HOME` 分别指定。没有专用变量时，编译和旧版运行会尝试 `JAVA_HOME`，未指定的运行时会使用 PATH。

## 运行

以下示例中的文件路径需对应本机已有的测试材料。脚本每次在项目 `run/` 下创建一个新目录，只绑定 `127.0.0.1` 的临时端口。测试服使用离线模式、白名单和固定的模拟玩家 `PocketProbe`。不会复用现有服务器目录。

```powershell
python -B src/it/run.py --eula ./qa/eula.txt --mode both --server ./qa/paper-1.21.5-114.jar --server ./qa/paper-26.4-71.jar
python -B src/it/run.py --eula ./qa/eula.txt --mode restart --server ./qa/folia-26.3-31.jar
python -B src/it/run.py --eula ./qa/eula.txt --mode restart --upgrade-from ./qa/paper-1.21.5-114.jar --server ./qa/paper-26.4-71.jar
python -B src/it/run.py --eula ./qa/eula.txt --mode all --extended --check-wire --server ./qa/paper-26.4-71.jar
```

- `--server` 可重复指定。各构建按顺序运行，每个构建有自己的世界和日志。
- `--upgrade-from` 仅用于 `--mode restart`。先在源版本生成待返还的 UUID 球，再将 `pending-returns.yml` 和 `mobs/` 复制到新版本的全新测试世界，执行返还和释放。运行器核对三次启动使用相同的 UUID，并检查释放后已消费该记录。此项只验证插件数据升级，不测试整个世界的升级。
- `--cache <目录>` 可提供服务端要求的原版 `mojang_<版本>.jar`。运行器按 Paperclip 内嵌的 SHA-256 核对后复制。省略时由 Paperclip 自行处理依赖，首次运行可能需要联网。
- `--jdk21 <目录>` 和 `--jdk25 <目录>` 可覆盖环境变量。默认测试依赖路径是 `target/it-classpath.txt`，可用 `--classpath` 改写。
- `--extended` 在 `entities` 阶段额外统计数据体积，在 `players` 阶段追加地面掉落、整叠扣减、发射时切换物品、权限撤销、模型数据和飞行超时测试。此选项对单独的 `restart` 阶段没有影响。
- `--check-wire` 在玩家阶段检查本地协议客户端实际收到的未压缩数据包。检查满球的 `PublicBukkitValues` 只含字符串 `pocketmobs:pbmobid`，并比对服务端记录 UUID。若出现内嵌生物字段，或含 UUID 的包里出现测试猪名，则判为失败。通过时输出 `PM_WIRE_OK`。这个检查适用于运行器创建的独立测试服。
- `--timeout` 是每次启动、运行探针的超时秒数，默认 360。运行器优先向自己启动的服务端发送 `stop`。输出包含日志路径和 `results.json`，程序返回非零表示至少一个构建未通过。临时世界和依赖在验证结束后可自行清理。

| 模式 | 验证范围 |
| --- | --- |
| `entities` | 不装 Vault。旧世界白名单迁移、2.1.4 黑白名单和宠物开关、空球和满球描述迁移、重载失败、球模板、真实实体捕获和释放、各版本可生成的非排除 Mob、错误数据、老球、取消生成、原版投掷器与发射器、跨区释放及 UUID 冲突 |
| `players` | 回环连接的协议客户端实际发出主手右键包。检查权限、命中与取消、未命中、耐久、投射物移除、满包重试、命令、菜单、扣款、退款、旧确认页与世界限制 |
| `both` | 默认。先执行 `entities`，再带测试用 Vault 重启并执行 `players` |
| `restart` | 连续启动三次。第一轮在 UUID 球飞行中停服，第二轮验证登录返还，第三轮检查同一 UUID 仅返还一颗、仍可释放原命名生物且复制品失效 |
| `all` | 在同一份临时世界依次完成以上五次启动 |

玩家测试中右键通过本地网络输入。菜单点击通过真实 Bukkit 视图上的事件触发，经济提供者是独立的测试替身。该测试不验证图形客户端显示、真实第三方经济实现、领地插件、外部数据库或多人压力。

## 复核日志

- 实体阶段保留 `item` 模式的全生物回归，再切换 `server` 和 `item` 互读。检查 `PM_STORAGE_DISPENSER_OK` 和 `PM_STORAGE_OK`，后者记录带 12 KiB 随机 PDC 的猪在两种模式下的完整物品字节数。测试还验证单一 UUID 键、隐藏名称和血量、无效记录、取消后重试、已缓存的生物对象和复制品不能重复生成。
- 玩家和重启阶段用 `server` 模式捕捉。检查 `PM_STORAGE_PLAYER_OK`，并核对三轮重启日志中 `PM_RETURNS_SEED`、`PM_RETURNS_RECOVER` 和 `PM_RETURNS_VERIFY` 的记录 UUID 一致。测试用的 UUID 只记录在临时服日志中。
- 普通玩家阶段发送 18 次主手使用请求，预期 15 次投射物发射事件，其中包括主动取消的发射。扩展阶段累计为 26 次请求、23 次发射事件。基础阶段验证原版狼的主人保护与背包返还。扩展阶段关闭两个背包返还选项，验证地面掉落，把农场球的捕捉率临时调至 100% 以消除随机失败，并让最后一颗雪球在空中停留超过 600 tick。
- 对照 `PM_CATALOG_OK` 后的生物名称和数量。测试会临时启用 `ALL_MOBS`，因此列表中包含默认配置未开放的生物。每个对象先保存，再将完整物品转成字节并重新读回，最后释放并核对类型和自定义 PDC。
- 扩展测试的 `PM_SIZES` 在同一批生物上记录 `getAsString()` 的 UTF-8 字节和新版压缩实体数据。完整物品的测量保留同一份模板、显示文本、次数和防堆叠标记，只替换生物字段，再分别调用 `ItemStack.serializeAsBytes()`。两组统计不可混用，均不能直接推算 TPS 或网络带宽。
- 每批次启动前会固定一份插件和样本副本。`results.json` 中的服务端、插件和固定样本 SHA-256 可用于区分测试材料。日志中出现测试故意触发的坏配方、超大实体和损坏旧数据警告是预期行为。任何探针断言失败、服务端错误、异常关服或丢失关键检查标记都应先查明原因。

## 固定样本

`fixtures/old-*.bin` 是 PocketMobs 2.0.0 在 Paper 1.21.4 #232 临时服中生成的四个 ItemStack。测试使用带鞍猪、带马铠的马、带固定模拟主人和项圈的狼、带自定义交易的图书管理员。样本含中文名称、引号和测试用 PDC。原插件 JAR 的 SHA-256 为 `57f1c4025ab2f2e62638684598d9ff487de9837a7ad9972dc7cc0e89c2fb5ef4`。

`fixtures/carry.bin` 是 2.2.0 在 Paper 1.21.5 #114 生成的村民满球。高版本读取后核对职业、等级、交易结果、已用次数、最大次数及 PDC。运行 1.21.5 的实体测试会在它自己的服务器目录产生新的 `carry.bin`，不会改写仓库样本。每次运行新世界和生物的 UUID 会变化。

## 可选的二进制接口检查

用 JDK 25 运行 `ApiLinkage.java`，传入待测插件以及一个或多个服务端启动后生成的 `libraries` 目录。

```powershell
& "$env:JAVA25_HOME/bin/java" src/it/ApiLinkage.java target/PocketMobs.jar ./qa/server-a/libraries ./qa/server-b/libraries
```

检查器读取已打包类的字段、构造器、方法调用和方法句柄，按 JVM 描述符在各组 Bukkit、Paper、Adventure 依赖中解析。它不会执行目标类的初始化代码。实际线程归属、序列化结果、事件取消和交互流程仍由实服检查覆盖。
