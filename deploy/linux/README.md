# Linux 公网部署准备（待目标服务器验证）

这些文件是部署模板，尚未在目标 Linux 发行版和 Nginx/MySQL 实例上验收。示例域名、证书和凭据均须替换，不要直接开放公网。正式切换之前先在隔离环境完成迁移、角色权限、附件、备份恢复、压力和故障测试，并保留原数据与回滚方案。

## 预期布局

- `/opt/bizopp/app.jar`：Spring Boot 打包产物；`/var/lib/bizopp`：工作目录，由 `bizopp` 系统用户管理。
- `/var/www/bizopp`：前端 `dist` 静态产物，由 Nginx 读取；`/api/` 代理至本机 `127.0.0.1:8081`。
- `/etc/bizopp/app.env`：应用与数据库凭据，建议 `root:root 0600`；`/etc/bizopp/backup.cnf`：仅备份账户可读的 MySQL 客户端配置。
- `/opt/bizopp/bin/backup-mysql.sh`：Linux MySQL 加密备份；`/var/lib/bizopp-backups`：单机加密备份目录，限制为备份账户访问。

需要 Java 21、Nginx、MySQL 8 兼容客户端、GnuPG、Bash、`flock`、`sha256sum` 和 systemd。实际安装包名称按发行版选择。创建无登录权限的 `bizopp` 和 `bizopp-backup` 独立系统用户及各自的组，使用受控配置建立相应目录；不要将本地 Windows 的 DPAPI 凭据文件直接用于 Linux。

## 准备与启动

1. 从可信构建产物复制 JAR、前端 `dist` 和 `deploy/linux` 模板。仅复制模板，不要将真实 `.env`、密钥或业务数据打进发布包。确保 `/opt/bizopp/app.jar` 可由 `bizopp` 读取，`/var/lib/bizopp/data` 可由其写入；Nginx 只能读取静态文件。
2. 在 MySQL 创建独立业务库及账号，限定访问来源，不开放数据库公网端口。把 `app.env.example` 安全复制到 `/etc/bizopp/app.env`，填入 URL、账号和高强度密钥；MySQL 密码和 JWT 密钥不要写到命令历史或日志。首次初始化空库需安全设置 `APP_BOOTSTRAP_PASSWORD`，完成后从环境文件移除。应用默认在启动时执行 Flyway，请预先验证数据库权限、备份和迁移；生产中应进一步实现和验证迁移账号与应用运行账号分离。
3. 空库首次启动时，生态数据导入器需要 `/var/lib/bizopp/data/partner/partner-catalog.xlsx`；真实数据迁移若已经包含 `ecosystem_import` 标记，则不应再次导入覆盖。清单和数据库均应单独、受控迁移。
4. 将 `bizopp.service` 安装到 systemd 单元目录并按发行版验证，确认 `/usr/bin/java` 路径、用户、目录及环境文件后再启动。后端应只监听 `127.0.0.1:8081`；本机 `curl -fsS http://127.0.0.1:8081/internal/health` 检查数据库连接。不要将该健康端点经反向代理公开。
5. 在 Nginx 的 `http` 上下文中使用 `nginx-public.conf.example`，替换域名及证书路径，并先执行 `nginx -t`。配置证书续期、可信反向代理和真实来源 IP；如果前面还有负载均衡，只允许可信代理提供来源 IP，否则限流可能失效或误伤。`nginx.conf.example` 仅为本机回环测试，不是公网配置。确认防火墙仅放行需要的端口，后端、数据库和管理端口不直接暴露公网。
6. 登录及注册在 Nginx 按来源 IP 做基础限流；应用对同一输入账号在 15 分钟窗口内的前 5 次失败进行计数，后续尝试返回 429，成功登录清除该账号计数。账号限流仅保存在单个应用进程的有界内存中，重启会清空、多实例不共享；大量并发请求可能在失败计数更新前同时通过检查，也可能被攻击者用来暂时阻止其他账号登录。它不能替代分布式防护、告警或安全评估。公网开放前应审查访问控制、附件、会话和模型外发风险，并根据环境进行渗透及负载测试。

## 数据备份

`bizopp-backup.service` 和定时器使用单独的 `bizopp-backup` 用户、`/etc/bizopp/backup.cnf` 和 `/var/lib/bizopp-backups`；需先创建目录、部署脚本并授予满足 MySQL 版本的最小备份权限。脚本使用 InnoDB 一致性快照，直接将数据流通过 GnuPG 加密为 `.sql.gpg`，并对密文生成 SHA-256；拒绝非 InnoDB 基表，备份期间禁止并发结构变更。默认不清理，须配置磁盘容量及失败告警，并将加密副本安全送至异机后做真实恢复测试。`bizopp-backup-check.service` 和定时器每 6 小时检查最新加密备份是否超过 48 小时以及摘要是否匹配；失败时 systemd 单元返回非零，但本模板不会主动发送通知，必须由外部监控采集失败状态。

在独立可信环境生成恢复用密钥，妥善离线保管私钥及其口令；将对应公钥导入仅用于备份的 `/var/lib/bizopp-backup-keyring`，在可信渠道核对完整指纹后，将其填入 `/etc/bizopp/backup.env`。服务端不应保存恢复私钥。脚本使用指定的完整指纹和 `--trust-model always`，因此必须独立核对指纹，不能直接信任未经验证的公钥。没有密钥、指纹错误或加密失败时任务失败，不生成完成的数据库备份；私钥或口令丢失会导致备份无法解密。恢复时在隔离环境校验密文摘要、用私钥解密，并只恢复到独立空库验收。解密后的 SQL 为明文，应严格控制访问。摘要不能防止攻击者同时替换文件和摘要，公钥加密本身也不证明备份来源，需结合独立保护的记录和访问控制。

配置备份另由 `bizopp-config-backup.service` 和定时器执行，将 `/etc/bizopp/app.env` 与 `/var/lib/bizopp/data/deepseek.properties` 分别通过 systemd `LoadCredential` 传递给独立的 `bizopp-config-backup` 用户，再加密为 `.tar.gpg` 并生成摘要。需要支持 `LoadCredential` 的 systemd（247 或更新版本），并预先创建该用户及其组；两个源文件都必须存在，否则任务失败。模型配置尚未生成时，应先确认应用使用的实际路径，安全创建空文件，绝不能覆盖已有配置。服务使用独立的 `/var/lib/bizopp-config-backups` 和 `/var/lib/bizopp-config-backup-keyring`；需向后者导入同一经独立核对指纹的公钥，并检查目录和文件权限。该服务有意获得这两个敏感配置文件的读取能力；私钥不应放在服务器上。`bizopp-config-backup-check.timer` 每 6 小时检查最新配置备份的时间和摘要，失败需要外部监控发现。

数据库和配置定时任务各自运行，并非同一原子快照；生态清单、证书、私钥和其他运维配置不在这些任务的范围内，需要单独规划备份。`backup-config.sh` 可用于受控的手动配置备份；`restore-config-empty.sh` 校验摘要并解密到独立私有空目录，限制允许的文件名、拒绝链接与覆盖，恢复后需人工核验，不能直接覆盖运行配置。Linux 模板关闭了管理员页面中专为 Windows 本机脚本实现的备份状态，运维需检查各 systemd 任务结果及外部监控。日志成功或哈希匹配不证明能够恢复。

例如，安装后由运维按目标系统检查（以下不会配置证书、账号或数据库）：

```sh
systemd-analyze verify /etc/systemd/system/bizopp.service /etc/systemd/system/bizopp-backup.service /etc/systemd/system/bizopp-backup.timer /etc/systemd/system/bizopp-backup-check.service /etc/systemd/system/bizopp-backup-check.timer
nginx -t
systemctl status bizopp.service bizopp-backup.timer bizopp-backup-check.timer
systemd-analyze verify /etc/systemd/system/bizopp-config-backup.service /etc/systemd/system/bizopp-config-backup.timer /etc/systemd/system/bizopp-config-backup-check.service /etc/systemd/system/bizopp-config-backup-check.timer
systemctl status bizopp-config-backup.timer bizopp-config-backup-check.timer
journalctl -u bizopp.service -n 100 --no-pager
journalctl -u bizopp-backup.service -n 100 --no-pager
journalctl -u bizopp-backup-check.service -n 100 --no-pager
```

对真实数据库执行备份和恢复前，需确认维护窗口、目标库、恢复时点及迁移权限。SQL 恢复可能部分成功；必须先恢复到独立空库并验收，不能直接覆盖运行库。

## 加密备份的独立恢复演练

`restore-mysql-gpg-empty.sh` 仅用于可信的本系统 mysqldump 备份，要求事先创建名称以 `bizopp_restore_` 开头的独立空库，具有相应权限的 MySQL 客户端配置，以及可解密备份的恢复 keyring。脚本校验密文 SHA-256 后在 `/dev/shm` 临时解密并检查输入，再确认目标库为空并导入；没有确认值、文件损坏、数据库非空或指定其他库名都会拒绝。`/dev/shm` 必须是 tmpfs 且具有足够空间容纳密文与明文；tmpfs 仍可能受系统交换空间配置影响。MySQL DDL 失败不保证回滚，失败后目标库可能部分导入，需人工检查并重新准备独立空库。

在可信恢复环境中预先准备并解锁恢复私钥，按实际路径设置以下环境变量（不要在命令中写入密码）：

```sh
BACKUP_FILE=/absolute/path/backup.sql.gpg \
MYSQL_CONFIG=/absolute/path/recovery-client.cnf \
MYSQL_DATABASE=bizopp_restore_example \
GNUPGHOME=/absolute/path/recovery-keyring \
RESTORE_CONFIRM=RESTORE_TO_EMPTY_DATABASE \
bash ./restore-mysql-gpg-empty.sh
```

SQL 内容检查不是不可信脚本的安全沙箱；密文摘要与公钥加密也不能证明文件来源，必须确保备份来源可信。执行后核验业务表、账号权限和附件，并记录恢复时点、耗时与结果。已在 WSL Ubuntu 的独立 MySQL 8.4 实例中用合成数据、测试密钥及附件完成备份和空库恢复，尚未在目标服务器或真实业务数据上完成此演练。
