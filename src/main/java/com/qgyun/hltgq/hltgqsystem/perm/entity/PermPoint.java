package com.qgyun.hltgq.hltgqsystem.perm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 按钮权限点定义（自建表 t_auto_hltgq_perm_point）。
 * <p>权限点 = 手写页面敏感按钮的统一编码，格式 {@code 模块:动作}（必须含冒号，小写），
 * 与平台低代码组件权限 key（{@code 组件ID.动作}，含点号）天然区分、互不干扰。
 * <p>存储复用平台 {@code t_apaas_auth_page.config_json.comps}（key=权限点编码），
 * 本表仅承载"定义清单"（编码 → 名称 / 所属页面），供权限页渲染与后端校验。
 */
@Data
@TableName("\"qixiao-apaas\".\"t_auto_hltgq_perm_point\"")
public class PermPoint {

    @TableId(value = "\"id\"", type = IdType.ASSIGN_UUID)
    private String id;

    @TableField("\"corp_code\"")
    private String corpCode;

    /** 权限点编码（模块:动作，如 rain:adjust） */
    @TableField("\"point_code\"")
    private String pointCode;

    /** 权限点名称（如 雨量数据修正） */
    @TableField("\"name\"")
    private String name;

    /** 所属页面 URL（如 /hltgq-site/rain-data-manage.html，供权限树按页面分组） */
    @TableField("\"page_url\"")
    private String pageUrl;

    @TableField("\"remark\"")
    private String remark;

    /** 是否启用：1=启用 0=停用 */
    @TableField("\"enabled\"")
    private Integer enabled;

    @TableField("\"sort_no\"")
    private Integer sortNo;

    @TableField("\"created_at\"")
    private LocalDateTime createdAt;

    @TableField("\"created_by\"")
    private String createdBy;

    @TableField("\"updated_at\"")
    private LocalDateTime updatedAt;

    @TableField("\"updated_by\"")
    private String updatedBy;
}
