package com.qgyun.hltgq.hltgqsystem.perm.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 平台页面权限（t_apaas_auth_page，只读）。
 * <p>config_json 结构：{"allow":bool, "role":roleId, "page":pageId,
 * "comps":[{"key":"组件ID.动作"|"模块:动作","allow":bool}]}。
 * 写入统一走平台模型接口（qx-apaas-run saveOrUpdates）保持平台缓存一致，本 Mapper 仅查询。
 */
@Data
@TableName("\"qixiao-apaas\".\"t_apaas_auth_page\"")
public class AuthPagePerm {

    @TableId("\"id\"")
    private String id;

    @TableField("\"corp_code\"")
    private String corpCode;

    /** 页面 / 菜单 id（与 t_apaas_sys_menu.id 同一 ID 体系） */
    @TableField("\"page_id\"")
    private String pageId;

    @TableField("\"app_id\"")
    private String appId;

    @TableField("\"role_id\"")
    private String roleId;

    /** 权限 JSON（allow / comps） */
    @TableField("\"config_json\"")
    private String configJson;

    @TableField("\"created_at\"")
    private LocalDateTime createdAt;

    @TableField("\"updated_at\"")
    private LocalDateTime updatedAt;

    @TableField("\"updated_by\"")
    private String updatedBy;
}
