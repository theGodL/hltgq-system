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
- MTH 用户：菜单仍为灌区一张图 + 实时监测 9 页（MTH 角色 10 条既有授权与原白名单一致）；数据仍只见麻塘湖（预置规则）；全部写按钮隐藏（MTH 无任何权限点）。
- 管理员：全部菜单 / 数据 / 按钮。
- default1、FSZ/SZ 等其他角色：完全不变（未启用菜单过滤；无规则=不限制；未注册权限点的按钮不受控）。
- 低代码页面：新页面写的权限数据与平台存储结构完全一致，低代码基座、组件权限（compId.动作）不受影响；旧「角色管理/角色分配」入口仅隐藏未删除，改回 `visible=1` 即回退。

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
| `menu.auth-filter-role-codes`（system） | `MTH` | 启用菜单授权过滤的角色编码；验证 default1 授权覆盖度（105/81 叶子，缺 14 个管理类菜单）后可加 `default1` |
| `auth.page-access-filter-role-codes`（site） | `MTH` | 页面访问遮罩过滤角色（与上一项保持一致） |
| `auth.platform-api-base`（system） | `http://220.179.1.110:8081/qx-api` | 平台接口基址（成员/页面权限代理） |
| `auth.data-scope.mth-dept-code` / `mth-role-code` | `mthsksnglzx` / `MTH` | 规则表为空时的回退判定（保留兜底） |

## 六、已知约束

- 角色成员管理的成员列表按 DB 直查（join 有效用户，历史 150 条 biz_id 为空的脏关联自动过滤不可见）；
- 页面权限保存走平台模型接口，若平台接口报错请检查平台服务可用性（错误信息会透出到页面）；
- 按钮权限点一期登记 23 个、实际接入 1 个试点页面（threshold-setting，新增/编辑/删除）；
  其余页面 SDK 已就绪，按权限点清单逐页加 `data-perm` + `@RequirePerm` 即生效（未标注的按钮不受控）；
- 已登录用户权限变更后需刷新页面生效（数据范围即时生效）；
- 主题插件 `hlt-theme-new` 本次未改动（服务端过滤 + 平台菜单库注入，主题零改动）。
