-- ============================================================
-- 菜单展示配置：删除「系统中心 > 系统中心」冗余中间层
-- 背景：顶层"系统中心"(fa177138) 下有一个同名的中间层"系统中心"(a2f6b234)，
--       展示为 系统中心 > 系统中心 > 组织管理/日志管理...
-- 现状：组织管理、日志管理已改挂到外层（管理页已操作，sort 1/2）；
--       本脚本完成剩余动作
-- 处理：① 隐藏中间层"系统中心"(a2f6b234) 自身 → 门户/接口不再输出该层
--       ② 其名下 3 个隐藏项（功能管理/任务监控/接口中心）改挂到外层，
--          避免以后在管理页放出时因"父节点被隐藏"而不显示
--       （仅改旁路配置，不修改平台菜单库；排序等其余配置保持不变）
-- 前置：已执行 menu_config_schema.sql / menu_config_init.sql / menu_config_hide_extra.sql
-- 执行：ksql -p 54321 -U system -d qixiao-apaas -f menu_config_center_flatten.sql
-- 幂等：重复执行结果一致
-- ============================================================

-- ① 隐藏中间层"系统中心"(a2f6b234)
UPDATE "qixiao-apaas".t_auto_hltgq_menu_config
SET visible = 0, updated_at = now(), updated_by = 'init'
WHERE menu_id = 'a2f6b234eacad261cbab306a2ce62b58';

-- ② 壳下 3 个隐藏项改挂外层系统中心(fa177138)
UPDATE "qixiao-apaas".t_auto_hltgq_menu_config
SET parent_id = 'fa177138f94a7ea01f549b1aa7893d03', updated_at = now(), updated_by = 'init'
WHERE menu_id IN ('xKEt1IrBuPhwlMhnxff', 'oETNvcmuLxloNmb1iqe', 'QS0xMAjkR4jyAtefSYk');
