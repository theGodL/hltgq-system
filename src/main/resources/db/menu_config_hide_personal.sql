-- 门户菜单隐藏：个人中心（9a8538fe 壳）与个人信息（MaQnoGHQ，平台权限接口新下发、置顶出现在门户）
-- 说明：
--   1) 渲染端已按 visible=0 做整枝净化（隐藏节点不向门户下发），执行后下一次 /menu/tree 请求即生效，无需重启；
--   2) 管理页仍会显示这两个节点（灰色开关），可随时恢复；
--   3) id 采用 "mc_" + menu_id 生成，配合 menu_id 防重，可重复执行（幂等）。

INSERT INTO "qixiao-apaas".t_auto_hltgq_menu_config
    (id, corp_code, menu_id, visible, created_at, updated_at, updated_by)
SELECT 'mc_9a8538fe173720857a031b8314073752', 'hltgq', '9a8538fe173720857a031b8314073752', 0, now(), now(), 'init'
WHERE NOT EXISTS (SELECT 1 FROM "qixiao-apaas".t_auto_hltgq_menu_config
                  WHERE menu_id = '9a8538fe173720857a031b8314073752');

INSERT INTO "qixiao-apaas".t_auto_hltgq_menu_config
    (id, corp_code, menu_id, visible, created_at, updated_at, updated_by)
SELECT 'mc_MaQnoGHQKmf3ijl0KkC', 'hltgq', 'MaQnoGHQKmf3ijl0KkC', 0, now(), now(), 'init'
WHERE NOT EXISTS (SELECT 1 FROM "qixiao-apaas".t_auto_hltgq_menu_config
                  WHERE menu_id = 'MaQnoGHQKmf3ijl0KkC');
