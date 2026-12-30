package com.qgyun.hltgq.hltgqsystem.menu.service;

import com.qgyun.hltgq.hltgqsystem.auth.UserContext;
import com.qgyun.hltgq.hltgqsystem.auth.UserContextHolder;
import com.qgyun.hltgq.hltgqsystem.auth.RolePermissionService;
import com.qgyun.hltgq.hltgqsystem.perm.PermGrantService;
import com.qgyun.hltgq.hltgqsystem.perm.mapper.RoleAdminQueryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 菜单授权过滤器：按登录人角色的页面授权（t_apaas_auth_page.allow）裁剪菜单树。
 * <p>口径（与原 MTH 白名单行为完全兼容）：
 * <ul>
 *   <li>管理员 / 无角色 / 角色未启用过滤：不过滤（返回 null）；</li>
 *   <li>用户角色中存在任一「启用过滤」角色（默认 MTH）：进入过滤，允许集合 =
 *       这些角色 allow=true 的 page_id 并集（page_id 与菜单 id 同一体系）；</li>
 *   <li>启用过滤但角色无任何授权记录 → 允许集合为空（安全语义：全隐藏，不放大权限）。</li>
 * </ul>
 * <p>MTH 角色 10 条既有授权（灌区一张图 + 实时监测 9 页）与原硬编码白名单结果一致。
 */
@Service
public class MenuAuthFilter {

    private static final Logger log = LoggerFactory.getLogger(MenuAuthFilter.class);

    /** 启用授权过滤的角色编码（逗号分隔）。新角色按需加入配置；无记录角色默认不过滤 */
    @Value("${menu.auth-filter-role-codes:MTH}")
    private String authFilterRoleCodes;

    @Autowired
    private RolePermissionService rolePermissionService;

    @Autowired
    private PermGrantService permGrantService;

    @Autowired
    private RoleAdminQueryMapper roleAdminQueryMapper;

    /**
     * 解析当前登录人的菜单允许集合；null = 不过滤（管理员 / 无启用过滤角色 / 判定异常放行原树）。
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
                return null;
            }
            Set<String> filterCodes = MenuSupport.parseIdSet(authFilterRoleCodes);
            if (filterCodes.isEmpty()) {
                return null;
            }
            boolean enterFilter = roles.stream()
                    .anyMatch(r -> filterCodes.contains(r.getRoleCode()));
            if (!enterFilter) {
                return null;
            }
            Set<String> allowed = new HashSet<>();
            for (RoleAdminQueryMapper.UserRoleRow role : roles) {
                if (!filterCodes.contains(role.getRoleCode())) {
                    continue;
                }
                allowed.addAll(permGrantService.allowPageIdsOfRole(role.getRoleId()));
            }
            log.info("菜单授权过滤生效 userId={}, allowedMenuIds={}", userId, allowed.size());
            return allowed;
        } catch (Exception e) {
            // 判定异常时不放大权限：返回空集合（全隐藏）优于越权展示
            log.error("菜单授权过滤判定失败 userId={}，按空集合处理：{}", userId, e.getMessage());
            return new HashSet<>();
        }
    }
}
