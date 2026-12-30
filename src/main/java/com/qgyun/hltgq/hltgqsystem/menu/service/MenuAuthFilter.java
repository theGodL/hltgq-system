package com.qgyun.hltgq.hltgqsystem.menu.service;

import com.qgyun.hltgq.hltgqsystem.auth.UserContext;
import com.qgyun.hltgq.hltgqsystem.auth.UserContextHolder;
import com.qgyun.hltgq.hltgqsystem.auth.RolePermissionService;
import com.qgyun.hltgq.hltgqsystem.perm.PermGrantService;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.RoleAdminQueryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 菜单授权过滤器：按登录人角色的页面授权（t_apaas_auth_page.allow）裁剪菜单树——通用机制。
 * <p>口径：
 * <ul>
 *   <li>管理员：不过滤（全量）；</li>
 *   <li>普通用户：取其**全部角色**页面授权集合的**交集（最严格）**作为可见菜单；
 *       page_id 与菜单 id 同一体系，分组节点由后代命中自动推导；</li>
 *   <li>交集语义的原因：default1（通用账户）是全员底盘角色（初始化为全量授权），
 *       受限角色（如 MTH）与它取交集才能正确生效，并集会被底盘全量稀释；</li>
 *   <li>未配置任何授权的角色（如新建角色）贡献空集 → 持有者看不到任何菜单
 *       （新角色需先在权限管理页配置权限、再分配成员）；</li>
 *   <li>无角色用户（现库不存在）：兜底不过滤保持现状。</li>
 * </ul>
 * <p>现存角色授权已由 role_admin_schema.sql 初始化：default1 / FSZ / SZ / ZZ / YXBZ / YXBY / ZZ-ZL
 * 全量（保持现状），MTH 10 条受限（灌区一张图 + 实时监测 9 页），内置管理员豁免。
 */
@Service
public class MenuAuthFilter {

    private static final Logger log = LoggerFactory.getLogger(MenuAuthFilter.class);

    @Autowired
    private RolePermissionService rolePermissionService;

    @Autowired
    private PermGrantService permGrantService;

    @Autowired
    private RoleAdminQueryMapper roleAdminQueryMapper;

    /**
     * 解析当前登录人的菜单允许集合；null = 不过滤（管理员 / 无角色兜底）。
     * 判定异常时返回空集合（全盲优于越权展示）。
     */
    public Set<String> resolveAllowedMenuIds() {
        UserContext user = UserContextHolder.currentUser();
        if (user == null || !StringUtils.hasText(user.getUserId())) {
            return null;
        }
        String userId = user.getUserId().trim();
        try {
            if (rolePermissionService.isSystemAdmin(userId)) {
                return null;
            }
            List<RoleAdminQueryMapper.UserRoleRow> roles = roleAdminQueryMapper.selectUserRoleRows(userId);
            if (roles == null || roles.isEmpty()) {
                // 无角色用户兜底：保持现状全量（现库不存在该情况，纯防御）
                return null;
            }
            Set<String> intersection = null;
            for (RoleAdminQueryMapper.UserRoleRow role : roles) {
                Set<String> allow = permGrantService.allowPageIdsOfRole(role.getRoleId());
                if (intersection == null) {
                    intersection = new HashSet<>(allow);
                } else {
                    intersection.retainAll(allow);
                }
            }
            log.info("菜单授权过滤生效 userId={}, roles={}, allowedMenuIds={}", userId,
                    roles.size(), intersection == null ? 0 : intersection.size());
            return intersection == null ? new HashSet<>() : intersection;
        } catch (Exception e) {
            // 判定异常时不放大权限：返回空集合（全隐藏）优于越权展示
            log.error("菜单授权过滤判定失败 userId={}，按空集合处理：{}", userId, e.getMessage());
            return new HashSet<>();
        }
    }
}
