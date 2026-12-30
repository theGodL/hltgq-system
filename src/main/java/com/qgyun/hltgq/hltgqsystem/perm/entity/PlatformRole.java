package com.qgyun.hltgq.hltgqsystem.perm.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 平台角色（t_apaas_auth_role，corp_code='hltgq'）。
 * <p>角色增删改查直写平台角色表（与平台「角色管理」低代码页面同表同构），
 * 写后清理平台 Redis 角色缓存（qx.auth.hltgq.role.{roleId} / user.{userId}）保证一致。
 * <p>内置角色标记：{@code type='#INNER#'}，另有编码白名单双重保护。
 */
@Data
@TableName("\"qixiao-apaas\".\"t_apaas_auth_role\"")
public class PlatformRole {

    @TableId(value = "\"id\"", type = IdType.ASSIGN_UUID)
    private String id;

    @TableField("\"corp_code\"")
    private String corpCode;

    /** 角色编码（唯一，创建后不可改） */
    @TableField("\"code\"")
    private String code;

    /** 角色名称 */
    @TableField("\"name\"")
    private String name;

    /** 角色描述 */
    @TableField("\"description\"")
    private String description;

    @TableField("\"group_id\"")
    private String groupId;

    /** 内置标记：#INNER#=内置角色 */
    @TableField("\"type\"")
    private String type;

    @TableField("\"created_at\"")
    private LocalDateTime createdAt;

    @TableField("\"created_by\"")
    private String createdBy;

    @TableField("\"updated_at\"")
    private LocalDateTime updatedAt;

    @TableField("\"updated_by\"")
    private String updatedBy;

    /** 是否内置角色（type='#INNER#' 或编码命中内置白名单） */
    public boolean isBuiltIn() {
        if ("#INNER#".equals(type)) {
            return true;
        }
        return "hltgq_default_admin".equals(code) || "administra".equals(code);
    }
}
