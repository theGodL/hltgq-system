-- =====================================================================================
-- 统一权限管理：按钮权限点表 + 部门/角色数据范围规则表 + 权限管理菜单注入
-- 数据库：KingbaseES V8R6（schema: qixiao-apaas）
-- 幂等：全部语句可重复执行
-- 上线时序：
--   第 1 段（建表 + 预置数据）：部署前执行，不影响存量行为；
--   第 2 段（菜单切换）：确认新页面验证通过后执行（隐藏旧「角色管理/角色分配」）。
-- =====================================================================================

-- ------------------------------------------------------------------
-- 第 1 段（部署前执行）
-- ------------------------------------------------------------------
-- 1.1 按钮权限点定义表（权限点 = 手写页面敏感按钮的统一编码，格式 模块:动作）
CREATE TABLE IF NOT EXISTS "qixiao-apaas"."t_auto_hltgq_perm_point" (
    "id"         varchar(32)  PRIMARY KEY,
    "corp_code"  varchar(64)  NOT NULL DEFAULT 'hltgq',
    "point_code" varchar(64)  NOT NULL,
    "name"       varchar(128) NOT NULL,
    "page_url"   varchar(255),
    "remark"     varchar(255),
    "enabled"    smallint     NOT NULL DEFAULT 1,
    "sort_no"    integer,
    "created_at" timestamp with time zone DEFAULT now(),
    "created_by" varchar(64),
    "updated_at" timestamp with time zone DEFAULT now(),
    "updated_by" varchar(64)
);
CREATE UNIQUE INDEX IF NOT EXISTS "uk_hltgq_perm_point_code"
    ON "qixiao-apaas"."t_auto_hltgq_perm_point" ("corp_code", "point_code");

-- 1.2 权限点初始化（未标注 data-perm / @RequirePerm 前仅登记，不产生实际控制）
INSERT INTO "qixiao-apaas"."t_auto_hltgq_perm_point"
    ("id", "corp_code", "point_code", "name", "page_url", "sort_no", "created_by")
VALUES
    ('pp_rain_adjust',       'hltgq', 'rain:adjust',         '雨量数据修正',   '/hltgq-site/rain-data-manage.html',        10, 'admin'),
    ('pp_rain_delete',       'hltgq', 'rain:delete',         '雨量数据删除',   '/hltgq-site/rain-data-manage.html',        11, 'admin'),
    ('pp_rain_import',       'hltgq', 'rain:import',         '雨量数据导入',   '/hltgq-site/rain-data-manage.html',        12, 'admin'),
    ('pp_threshold_edit',    'hltgq', 'threshold:edit',      '阈值新增编辑',   '/hltgq-site/threshold-setting.html',       20, 'admin'),
    ('pp_threshold_delete',  'hltgq', 'threshold:delete',    '阈值删除',       '/hltgq-site/threshold-setting.html',       21, 'admin'),
    ('pp_gate_control',      'hltgq', 'gate:control',        '闸门远程控制',   '/hltgq-site/gate-monitor-page.html',       30, 'admin'),
    ('pp_video_ptz',         'hltgq', 'video:ptz',           '云台控制',       '/hltgq-device/monitor.html',               35, 'admin'),
    ('pp_video_playback',    'hltgq', 'video:playback',      '录像回放',       '/hltgq-device/playback.html',              36, 'admin'),
    ('pp_waterplan_publish', 'hltgq', 'waterplan:publish',   '用水计划下达',   '/hltgq-site/water-plan-list.html',         40, 'admin'),
    ('pp_allocation_issue',  'hltgq', 'allocation:issue',    '配水指令下发',   '/hltgq-site/water-allocation-decision.html', 41, 'admin'),
    ('pp_workorder_dispatch','hltgq', 'workorder:dispatch',  '工单派发',       '/hltgq-site/work-order-list.html',         50, 'admin'),
    ('pp_workorder_delete',  'hltgq', 'workorder:delete',    '工单删除',       '/hltgq-site/work-order-list.html',         51, 'admin'),
    ('pp_patrol_plan_edit',  'hltgq', 'patrol:plan-edit',    '巡检计划编辑',   '/hltgq-site/patrol-plan-list.html',        60, 'admin'),
    ('pp_patrol_plan_delete','hltgq', 'patrol:plan-delete',  '巡检计划删除',   '/hltgq-site/patrol-plan-list.html',        61, 'admin'),
    ('pp_patrol_issue_handle','hltgq','patrol:issue-handle', '巡检问题处理',   '/hltgq-site/patrol-issue-list.html',       62, 'admin'),
    ('pp_inventory_inbound', 'hltgq', 'inventory:inbound',   '物资入库',       '/hltgq-site/inventory-material.html',      70, 'admin'),
    ('pp_inventory_outbound','hltgq', 'inventory:outbound',  '物资出库',       '/hltgq-site/inventory-material.html',      71, 'admin'),
    ('pp_inventory_audit',   'hltgq', 'inventory:audit',     '出入库单审核',   '/hltgq-site/inventory-order-list.html',    72, 'admin'),
    ('pp_duty_edit',         'hltgq', 'duty:edit',           '排班编辑',       '/hltgq-site/duty-management.html',         80, 'admin'),
    ('pp_duty_handover',     'hltgq', 'duty:handover',       '交接班确认',     '/hltgq-site/duty-handover.html',           81, 'admin'),
    ('pp_msg_rule_edit',     'hltgq', 'msg:rule-edit',       '消息规则编辑',   '/hltgq-site/message-rule-setting.html',    90, 'admin'),
    ('pp_wres_config_edit',  'hltgq', 'wres:config-edit',    '水资源配置编辑', '/hltgq-site/water-resource-config.html',   91, 'admin'),
    ('pp_canal_sort_edit',   'hltgq', 'canal:sort-edit',     '渠系站点排序',   '/hltgq-site/canal-sort.html',              92, 'admin'),
    ('pp_station_import',    'hltgq', 'station:import',      '站点导入',       '/hltgq-site/station-manage-import.html',   93, 'admin'),
    ('pp_menu_admin',        'hltgq', 'menu:admin',          '菜单管理操作',   '/hltgq-system/menu-admin.html',            99, 'admin')
ON CONFLICT ("corp_code", "point_code") DO NOTHING;

-- 1.3 部门 / 角色数据范围规则表（平台无数据范围概念，自建；匹配按 subject_code）
--     v2（2027-01-01）：config_json 支持 scope_code=custom 的自定义点位集合（{"stationIds":[...]}），
--     已在生产库执行 ALTER TABLE ... ADD COLUMN IF NOT EXISTS "config_json" text
CREATE TABLE IF NOT EXISTS "qixiao-apaas"."t_auto_hltgq_data_scope_rule" (
    "id"           varchar(32) PRIMARY KEY,
    "corp_code"    varchar(64) NOT NULL DEFAULT 'hltgq',
    "subject_type" varchar(16) NOT NULL,              -- ORG=部门 / ROLE=角色
    "subject_id"   varchar(64),                       -- 部门 / 角色 id（展示冗余）
    "subject_code" varchar(64) NOT NULL,              -- 部门编码 / 角色编码（匹配键）
    "scope_code"   varchar(16) NOT NULL,              -- all=全部 / mth=麻塘湖 / hlt=花凉亭 / custom=自定义点位
    "config_json"  text,                              -- custom 时：{"stationIds":["档案主键",...]}
    "enabled"      smallint     NOT NULL DEFAULT 1,
    "remark"       varchar(255),
    "created_at"   timestamp with time zone DEFAULT now(),
    "created_by"   varchar(64),
    "updated_at"   timestamp with time zone DEFAULT now(),
    "updated_by"   varchar(64),
    CONSTRAINT "uk_hltgq_scope_rule" UNIQUE ("corp_code", "subject_type", "subject_code")
);
-- 幂等补列（已建表环境）
ALTER TABLE "qixiao-apaas"."t_auto_hltgq_data_scope_rule" ADD COLUMN IF NOT EXISTS "config_json" text;

-- 1.4 预置规则：兼容现有 MTH 部门 / 角色判定（部门规则优先于角色规则，多规则取最受限）
INSERT INTO "qixiao-apaas"."t_auto_hltgq_data_scope_rule"
    ("id", "corp_code", "subject_type", "subject_id", "subject_code", "scope_code", "enabled", "remark", "created_by")
VALUES
    ('dsr_org_mth', 'hltgq', 'ORG',  'K0JinBouPL3nOSjX250', 'mthsksnglzx', 'mth', 1, '麻塘湖水库枢纽管理中心（部门，兼容原硬编码）', 'admin'),
    ('dsr_role_mth','hltgq', 'ROLE', 'xbWCQIpPgF5yFMD9vm3', 'MTH',         'mth', 1, '麻塘湖业主（角色，兼容原硬编码）',             'admin')
ON CONFLICT ("corp_code", "subject_type", "subject_code") DO NOTHING;

-- 1.5 现存角色菜单授权初始化（通用菜单过滤的前提数据）：
--     通用过滤按"用户全部角色授权的交集"裁剪菜单，因此每个非内置角色都需有授权记录，
--     否则其持有者将看不到任何菜单（交集为空）。
--     初始化口径 = 保持现状：
--     · default1 / FSZ / SZ / ZZ / YXBZ / YXBY / ZZ-ZL → 全部已启用菜单叶子（现状全量可见）；
--     · MTH 保持既有 10 条受限授权（灌区一张图 + 实时监测 9 页），不在此补全；
--     · 内置管理员（hltgq_default_admin / administra）豁免过滤，无需授权记录；
--     · 幂等：按 (role_id, page_id) 已存在 allow=true 记录则跳过。
--     ⚠️ KingbaseES V8R6 兼容性（实测 2026-12-30）：
--     · 本库 md5() 为恒定值函数（不同输入同哈希），不可用于生成 id → 用 sys_guid()；
--     · JSON 风格字符串字面量经 || 拼接会被错误求值（存出 "true"/"false"）→ 用 concat()；
--     · t_apaas_auth_page 的 created_at/created_by/updated_at/updated_by 均 NOT NULL → 必须显式赋值。
--     · 已于 2026-12-30 在生产库执行并验证：default1 等 7 角色各 81 叶子、MTH 保持 10 条。
INSERT INTO "qixiao-apaas"."t_apaas_auth_page"
    ("id", "corp_code", "config_json", "_source", "page_id", "role_id", "created_at", "created_by", "updated_at", "updated_by")
SELECT
    substr(lower(sys_guid()), 1, 21),
    'hltgq',
    concat('{"allow":true,"role":"', r."id", '","page":"', m."id", '"}'),
    'AsLaLUASp3yH2sp35Bj',
    m."id", r."id", now(), 'admin', now(), 'admin'
FROM "qixiao-apaas"."t_apaas_auth_role" r
CROSS JOIN "qixiao-apaas"."t_apaas_sys_menu" m
WHERE r."corp_code" = 'hltgq'
  AND r."code" IN ('default1', 'FSZ', 'SZ', 'ZZ', 'YXBZ', 'YXBY', 'ZZ-ZL')
  AND m."corp_code" = 'hltgq'
  AND m."type" = '#LINK#'
  AND m."use_status" = '#ENABLED#'
  -- 排除「权限管理」入口：该菜单仅管理员可见（豁免过滤），不初始化给普通角色，避免重复执行本段时误授权
  AND m."id" <> 'HltgqRolePermMenu001'
  AND NOT EXISTS (
    SELECT 1 FROM "qixiao-apaas"."t_apaas_auth_page" p
    WHERE p."corp_code" = 'hltgq'
      AND p."role_id" = r."id"
      AND p."page_id" = m."id"
      AND p."config_json" LIKE '%"allow":true%');

-- ------------------------------------------------------------------
-- 第 2 段（新页面验证通过后执行：菜单切换）
-- ------------------------------------------------------------------

-- 2.1 注入「权限管理」菜单（平台菜单库直接插入，与手写页面 url 型菜单同构；
--     主题按 id 反查平台配置后经 $q.openLink 打开，主题插件零改动）
INSERT INTO "qixiao-apaas"."t_apaas_sys_menu"
    ("id", "corp_code", "name", "type", "icon", "app_id", "config_json",
     "app_parent", "menu_parent", "source_id", "show_order", "category", "use_status", "created_by")
SELECT
    'HltgqRolePermMenu001', 'hltgq', '权限管理', '#LINK#',
    '{"code":"team","lib":"图标库","type":"system","isSystem":true,"groupName":"操作","bgColor":"var(--colorPrimaryBg)","name":"team","iconColor":"var(--colorPrimary)"}',
    'nBmvmHzKGW0auoPLc05',
    '{"name":"权限管理","linkType":"url","url":"/hltgq-system/role-permission.html","openType":"page"}',
    'yUVHRKUpW201sOjSYOy', 'yUVHRKUpW201sOjSYOy', 'HltgqRolePermMenu001',
    6, '#SYSTEM#', '#ENABLED#', 'admin'
WHERE NOT EXISTS (
    SELECT 1 FROM "qixiao-apaas"."t_apaas_sys_menu"
    WHERE "corp_code" = 'hltgq' AND "id" = 'HltgqRolePermMenu001'
);

-- 2.2 隐藏旧「角色管理」「角色分配」入口（旁路配置显隐，可随时改回 visible=1 回滚）
--     ⚠️ KingbaseES V8R6 的 md5() 为恒定值函数，id 生成用 sys_guid()（已实测可用）。
INSERT INTO "qixiao-apaas"."t_auto_hltgq_menu_config"
    ("id", "corp_code", "menu_id", "visible", "created_at", "updated_at", "updated_by")
SELECT substr(lower(sys_guid()), 1, 21), 'hltgq', 'Hhbc14qISkBoxiBYSYp', 0, now(), now(), 'admin'
WHERE NOT EXISTS (
    SELECT 1 FROM "qixiao-apaas"."t_auto_hltgq_menu_config"
    WHERE "corp_code" = 'hltgq' AND "menu_id" = 'Hhbc14qISkBoxiBYSYp'
);
INSERT INTO "qixiao-apaas"."t_auto_hltgq_menu_config"
    ("id", "corp_code", "menu_id", "visible", "created_at", "updated_at", "updated_by")
SELECT substr(lower(sys_guid()), 1, 21), 'hltgq', 'Zm2bI895u9JkvG3HhiR', 0, now(), now(), 'admin'
WHERE NOT EXISTS (
    SELECT 1 FROM "qixiao-apaas"."t_auto_hltgq_menu_config"
    WHERE "corp_code" = 'hltgq' AND "menu_id" = 'Zm2bI895u9JkvG3HhiR'
);
UPDATE "qixiao-apaas"."t_auto_hltgq_menu_config"
SET "visible" = 0, "updated_by" = 'admin', "updated_at" = now()
WHERE "corp_code" = 'hltgq' AND "menu_id" IN ('Hhbc14qISkBoxiBYSYp', 'Zm2bI895u9JkvG3HhiR');

-- 2.3 回滚脚本（如需恢复旧入口）：
-- UPDATE "qixiao-apaas"."t_auto_hltgq_menu_config" SET "visible"=1, "updated_by"='admin', "updated_at"=now()
--   WHERE "corp_code"='hltgq' AND "menu_id" IN ('Hhbc14qISkBoxiBYSYp','Zm2bI895u9JkvG3HhiR');
-- DELETE FROM "qixiao-apaas"."t_apaas_sys_menu" WHERE "corp_code"='hltgq' AND "id"='HltgqRolePermMenu001';

-- 1.2.1 权限点说明文案（供权限管理页悬浮提示展示，2026-01-02）
UPDATE "qixiao-apaas"."t_auto_hltgq_perm_point" SET "remark" = CASE "point_code"
  WHEN 'rain:adjust' THEN '雨量数据管理页的「补偿值修正」：对某站某设备的雨量数据加减一个补偿值，用于修正传感器偏差。勾选后才能新增/修改补偿配置。'
  WHEN 'rain:delete' THEN '雨量数据管理页的「删除数据」：删除某时段的雨量记录（不可恢复，删除时须填写设备补偿）。高危操作，建议只给管理员。'
  WHEN 'rain:import' THEN '雨量数据管理页的「导入」：批量导入雨量数据。'
  WHEN 'threshold:edit' THEN '阈值设置页的「新增/编辑」：为站点设置告警阈值（警戒值/警戒方向）。勾选后才能新增和修改阈值。'
  WHEN 'threshold:delete' THEN '阈值设置页的「删除」：删除已配置的阈值，删除后该站点不再按此阈值告警。'
  WHEN 'gate:control' THEN '闸门监测页的「远程控制」：向闸门下发开/关/停指令（recall/recall-confirm）。涉及现场设备动作，高危，建议只给闸门运维负责人。'
  WHEN 'gate:param-edit' THEN '闸门监测页的「流量参数编辑」：修改闸站流量计算参数（如流量系数）。影响流量统计结果，建议只给业务负责人。'
  WHEN 'site:sort-edit' THEN '雨量监测页的「站点排序」：调整站点在页面上的显示顺序，影响所有用户看到的顺序。'
  WHEN 'stppn:manage' THEN '水位数据的人工管理：人工录入/修改/删除水位数据，以及删除前预检、删除、恢复等操作。'
  WHEN 'river:edit' THEN '河道数据的编辑：新增/修改/删除河道水情数据。'
  WHEN 'video:ptz' THEN '视频监测页的「云台控制」：转动摄像头（上下左右）、变焦、停止。只有球机/云台机型才有此面板。涉及现场设备，建议只给值班/运维角色。'
  WHEN 'video:playback' THEN '视频监测的「录像回放」：查看历史录像。'
  WHEN 'waterplan:publish' THEN '用水计划管理页的「计划下达」：把用水计划下达到各管理所。'
  WHEN 'allocation:issue' THEN '渠系配水决策页的「配水指令下发」：下发配水指令到现场。'
  WHEN 'workorder:dispatch' THEN '工单管理页的「派发」：把工单派给处理人。'
  WHEN 'workorder:delete' THEN '工单管理页的「删除」：删除工单记录。'
  WHEN 'patrol:plan-edit' THEN '巡检计划页的「编辑」：新增/修改巡检计划。'
  WHEN 'patrol:plan-delete' THEN '巡检计划页的「删除」：删除巡检计划。'
  WHEN 'patrol:issue-handle' THEN '问题记录页的「处理」：对巡检发现的问题进行处理/闭环。'
  WHEN 'inventory:inbound' THEN '物资管理页的「入库」：新增物资入库单。'
  WHEN 'inventory:outbound' THEN '物资管理页的「出库」：新增物资出库单。'
  WHEN 'inventory:audit' THEN '出入库管理页的「审核」：审核出入库单。'
  WHEN 'duty:edit' THEN '值班管理页的「排班编辑」：新增/修改值班排班。'
  WHEN 'duty:handover' THEN '值班交接班页的「交接确认」：确认接班/交班。'
  WHEN 'msg:rule-edit' THEN '消息规则设置页的编辑：修改消息接收规则、短信接收人（含增删改、导入导出）。'
  WHEN 'wres:config-edit' THEN '水资源配置页的编辑：修改水资源配置参数。'
  WHEN 'canal:sort-edit' THEN '渠系排序页的保存：调整渠系/站点的排序，影响所有页面的显示顺序。'
  WHEN 'station:import' THEN '站点管理的「导入」：批量导入站点档案。'
  WHEN 'station:bind' THEN '站点详情页的「绑定」：把站点绑定到设备/渠道（站点归属关系维护）。'
  WHEN 'wsaving:edit' THEN '节水管理模块的编辑：节水方案、节水指标、年报数据的增删改。'
  WHEN 'menu:admin' THEN '菜单管理页的操作：修改菜单结构/显隐/排序（影响所有用户）。'
  ELSE "remark"
END, "updated_by" = 'admin', "updated_at" = now()
WHERE "corp_code" = 'hltgq';
