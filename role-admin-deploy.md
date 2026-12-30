# 统一权限管理 · 部署与使用说明

> 替代平台低代码「角色管理 / 角色分配」，提供：角色增删改查、角色成员（人员/部门/黑名单/总览）、
> 功能权限（页面 + 按钮权限点）、部门/角色数据范围。页面：`/hltgq-system/role-permission.html`。

## 一、实现范围

| 模块 | 实现 | 位置 |
|---|---|---|
| 角色增删改查 | 直写平台角色表 + 清平台 Redis 角色缓存；内置角色（hltgq_default_admin/administra）禁删禁改码、权限固定全部 | hltgq-system `perm/RoleAdminService` |
| 角色成员 | 代理平台接口 `/qx-apaas-auth/role/{id}/group`（TMS 已验证），添加/移除后清平台用户角色缓存 | `perm/PlatformAuthClient` |
| 功能权限（页面） | 读平台表 `t_apaas_auth_page.allow`，写平台模型 `saveOrUpdates`（与低代码基座同口径，可回退） | `perm/RoleAdminService.savePermissions` |
| 按钮权限点 | 复用平台 `comps` 存储（key=模块:动作），定义表 `t_auto_hltgq_perm_point`；前端 `perm.js` 隐藏按钮 + `@RequirePerm` 接口兜底 | `perm/PermGrantService`、static/perm.js |
| 数据范围 | 自建规则表 `t_auto_hltgq_data_scope_rule`（部门优先于角色、多规则取最受限 mth>hlt>all），site/system 两端 `DataScopeService` 读规则，85 处调用点零改动 | `perm/ScopeRuleService` |
| 菜单过滤 | `/hltgq-system/menu/tree` 按角色页面授权过滤（`menu.auth-filter-role-codes` 默认 MTH），替代原 MTH 硬编码白名单 | `menu/service/MenuAuthFilter` |
| 页面访问遮罩 | `perm.js` 调 `/auth/perm/page-access`，未授权页面显示无权访问遮罩 | site `PermController` |
| 操作日志 | 角色表/成员/页面权限/菜单库已在 oplog 监控清单；自建 2 表已加入 `oplog-tables.json` | hltgq-system |

**兼容性（上线即保持现状）**：
- 通用菜单过滤：全部非管理员用户按角色授权交集过滤；SQL 1.5 段已初始化 default1（补齐 81 个菜单叶子全量）与
  FSZ/SZ/ZZ/YXBZ/YXBY/ZZ-ZL（全量，虽暂无成员，防止后续挂角色即全盲）；**MTH 用户 = MTH(10 条) ∩ default1(全量) = 灌区一张图 + 实时监测 9 页**，与原白名单一致；
- MTH 数据范围：仅麻塘湖（预置规则，监测页 Tab 强制麻塘湖）；
- MTH 写按钮隐藏、接口 403（无任何权限点）；
- 管理员：全部菜单 / 数据 / 按钮；
- 新建角色：默认无菜单（授权交集为空），先配置权限再分配成员；
- 低代码页面：权限数据与平台存储同构，旧入口仅隐藏可回退。

## 二、上线步骤

1. **执行 SQL（部署前）**：`hltgq-system/src/main/resources/db/role_admin_schema.sql` 第 1 段
   （建 2 张自建表 + 预置 MTH 数据范围规则 + 23 个按钮权限点定义；幂等可重复执行）。
2. **部署服务**：`hltgq-system`、`hltgq-site` 同批发布（接口/页面版本需配套）。
3. **验证新页面**（管理员登录 → 直接访问 `/hltgq-system/role-permission.html`）：
   角色列表/成员/功能权限/数据权限四块读写；用测试角色改一次数据范围并确认生效。
4. **执行菜单切换（第 2 段 SQL）**：注入「权限管理」菜单（`t_apaas_sys_menu`，主题零改动）+
   隐藏旧「角色管理/角色分配」（`t_auto_hltgq_menu_config` visible=0）。
5. **回归验证**（见下方清单）。

## 三、上线验证清单

- [ ] 管理员：菜单全量、数据全量、新页面四块功能可用；
- [ ] MTH 用户：菜单 = 灌区一张图 + 实时监测；数据仅麻塘湖；阈值页面写按钮隐藏、接口 403；
- [ ] MTH 部门用户（未挂 MTH 角色的部门新员工）：行为同上（部门规则兜底）；
- [ ] default1 用户：菜单/数据/按钮与上线前完全一致；
- [ ] 新建测试角色 → 默认无菜单 → 功能权限勾选 1 个页面 → 该角色用户重启/刷新后仅见该页；
- [ ] 删除有成员的角色被拒绝、删除内置角色被拒绝、角色编码重复被拒绝；
- [ ] 成员添加/移除后，平台用户中心与缓存一致（重新登录角色生效）；
- [ ] 权限变更记入操作日志（系统中心 → 操作日志）；
- [ ] 低代码页面抽查（含 default1 已配置组件权限的页面）打开与按钮行为正常。

## 四、回滚

| 场景 | 操作 |
|---|---|
| 恢复旧角色入口 | `UPDATE t_auto_hltgq_menu_config SET visible=1 WHERE menu_id IN ('Hhbc14qISkBoxiBYSYp','Zm2bI895u9JkvG3HhiR')`（SQL 文件内含回滚脚本） |
| 数据范围回退旧行为 | 全部规则 `enabled=0` → DataScopeService 自动回退旧硬编码判定（代码内 fallback） |
| 按钮权限回退 | 权限管理页取消勾选权限点，或 `t_auto_hltgq_perm_point.enabled=0`（定义停用后校验豁免） |
| 代码回滚 | 两服务回退上一版本；无破坏性数据库变更 |

## 五、配置项（application.properties，默认值即生效）

| 配置 | 默认 | 说明 |
|---|---|---|
| `auth.platform-api-base`（system） | `http://220.179.1.110:8081/qx-api` | 平台接口基址（成员/页面权限代理） |
| `auth.data-scope.mth-dept-code` / `mth-role-code` | `mthsksnglzx` / `MTH` | 规则表为空时的回退判定（保留兜底） |

> 菜单过滤已**通用化**（不再按角色编码清单启用）：所有非管理员用户按其全部角色授权的**交集（最严格）**
> 过滤菜单与页面访问权。SQL 第 1.5 段已把 default1 / FSZ / SZ / ZZ / YXBZ / YXBY / ZZ-ZL 初始化为
> 全量授权（保持现状），MTH 保持 10 条受限授权；新角色默认无菜单（先配置权限再分配成员）。

## 六、数据库兼容性实测记录（KingbaseES V8R6，2026-12-30 生产库实测）

| 坑 | 现象 | 应对 |
|---|---|---|
| `md5()` 为恒定值函数 | 不同输入返回同一哈希（b326b506...），不可用于生成 id | id 生成用 `sys_guid()`（实测 100 次全唯一；`gen_random_uuid()`/`uuid_generate_v4()` 不存在） |
| JSON 字面量 + `||` 拼接被错误求值 | `'{"allow":true,...}' || r.id` 存入后变成 `"true"`/`"false"`，且 INSERT 仍报成功 | config_json 拼接用 `concat()` 函数 |
| `t_apaas_auth_page` 四字段 NOT NULL | created_at/created_by/updated_at/updated_by 缺一即插入失败 | 初始化语句显式赋值（now()/'admin'） |

以上三点已写回 `role_admin_schema.sql` 注释与实现，重跑安全。

## 七、已知约束

- ⚠️ **阈值设置写操作管理员化（上线即生效）**：`ThresholdController` 新增/编辑/删除已标注
  `@RequirePerm("threshold:edit"/"threshold:delete")`，上线后只有管理员和被勾选权限点的角色可以维护阈值，
  default1 等普通用户变为只读（页面按钮自动隐藏、接口 403）。如需给业务角色开放，
  在权限管理页 → 该角色功能权限 → 阈值设置 → 勾选对应权限点即可；
- **SQL 直接改库后缓存刷新**：`role_admin_schema.sql` 走 DB 直写不经过服务，页面授权缓存版本号不会自动递增。
  若在服务已运行的状态下补执行 SQL（如 1.5 段初始化），需在 Redis 执行 `INCR qx.auth.page.version` 立即生效，
  或等待缓存 TTL（5 分钟）自然过期；首次上线（先 SQL 后部署）无此问题；

- 角色成员管理的成员列表按 DB 直查（join 有效用户，历史 150 条 biz_id 为空的脏关联自动过滤不可见）；
- 页面权限保存走平台模型接口，若平台接口报错请检查平台服务可用性（错误信息会透出到页面）；
- 按钮权限点一期登记 23 个、实际接入 1 个试点页面（threshold-setting，新增/编辑/删除）；
  其余页面 SDK 已就绪，按权限点清单逐页加 `data-perm` + `@RequirePerm` 即生效（未标注的按钮不受控）；
- 交互约定：系统中心 / 个人中心类菜单（#SYSTEM# / #PERSON#，含角色管理、菜单管理、日志等）不在功能权限树中
  展示与配置（普通角色本不应配置管理入口），其授权记录维持平台存量；如需收紧系统类菜单需在平台侧处理；
- 已登录用户权限变更后需刷新页面生效（数据范围即时生效）；
- 主题插件 `hlt-theme-new` 本次未改动（服务端过滤 + 平台菜单库注入，主题零改动）。
