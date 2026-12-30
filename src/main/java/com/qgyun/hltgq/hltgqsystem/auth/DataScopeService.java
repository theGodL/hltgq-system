package com.qgyun.hltgq.hltgqsystem.auth;

import com.qgyun.hltgq.hltgqsystem.perm.ScopeRuleService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 数据范围服务（按当前登录人的部门 / 角色 / 规则判定可见数据范围）。
 * <p>判定逻辑已收敛至 {@link ScopeRuleService}（规则表 t_auto_hltgq_data_scope_rule：
 * 部门 / 角色 → all / mth / hlt；部门规则优先、同类取最受限；无启用规则回退旧硬编码判定）。
 * 系统管理员（superAdmin / 管理员角色）豁免数据范围限制。
 * 本类保留既有对外口径（currentScope / isMthScoped）供 AuthController 等调用。
 */
@Service
public class DataScopeService {

    private static final Logger log = LoggerFactory.getLogger(DataScopeService.class);

    /** 数据范围：麻塘湖灌区 */
    public static final String SCOPE_MTH = ScopeRuleService.SCOPE_MTH;

    /** 数据范围：花凉亭灌区 */
    public static final String SCOPE_HLT = ScopeRuleService.SCOPE_HLT;

    @Autowired
    private ScopeRuleService scopeRuleService;

    @Autowired
    private RolePermissionService rolePermissionService;

    /**
     * 当前登录人的数据范围：命中受限规则返回 mth / hlt，其余返回 null（不受限）。
     * 系统管理员豁免（恒返回 null）。
     */
    public String currentScope() {
        UserContext user = UserContextHolder.currentUser();
        if (user == null || !StringUtils.hasText(user.getUserId())) {
            return null;
        }
        try {
            if (rolePermissionService.isAdmin(user)) {
                return null;
            }
        } catch (Exception e) {
            // 管理员判定异常不阻断数据范围判定（继续走规则），由权限体系自身兜底
            log.warn("管理员判定异常，数据范围按规则继续: {}", e.getMessage());
        }
        return scopeRuleService.resolveScope(user.getUserId().trim());
    }

    /** 当前登录人是否限定麻塘湖数据范围 */
    public boolean isMthScoped() {
        return SCOPE_MTH.equals(currentScope());
    }
}
