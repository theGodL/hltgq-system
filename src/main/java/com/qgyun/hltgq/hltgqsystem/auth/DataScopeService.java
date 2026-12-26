package com.qgyun.hltgq.hltgqsystem.auth;

import com.qgyun.hltgq.hltgqsystem.mapper.UserScopeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 数据范围服务（按当前登录人的部门 / 角色判定可见数据范围）。
 * <p>业务口径：部门编码 {@code mthsksnglzx}（麻塘湖水库枢纽管理中心）或角色编码 {@code MTH}（麻塘湖业主）
 * 的登录人，数据范围限定为麻塘湖灌区（{@code dataScope="mth"}）；其余登录人为 null（不受限）。
 * <p>部门/角色编码从平台 UC/角色关系表只读查询，本地缓存 5 分钟。
 */
@Service
public class DataScopeService {

    private static final Logger log = LoggerFactory.getLogger(DataScopeService.class);

    /** 数据范围：麻塘湖灌区 */
    public static final String SCOPE_MTH = "mth";

    /** 判定结果本地缓存 TTL（毫秒） */
    private static final long CACHE_TTL_MS = 5 * 60 * 1000L;

    /** 命中即限定麻塘湖数据范围的部门编码（逗号分隔，可配置） */
    @Value("${auth.data-scope.mth-dept-code:mthsksnglzx}")
    private String mthDeptCode;

    /** 命中即限定麻塘湖数据范围的角色编码（逗号分隔，可配置） */
    @Value("${auth.data-scope.mth-role-code:MTH}")
    private String mthRoleCode;

    @Autowired
    private UserScopeMapper userScopeMapper;

    /** userId → (scope, expireAt) */
    private final ConcurrentHashMap<String, CachedScope> scopeCache = new ConcurrentHashMap<>();

    /** 当前登录人的数据范围：命中麻塘湖部门/角色返回 "mth"，其余返回 null */
    public String currentScope() {
        UserContext user = UserContextHolder.currentUser();
        if (user == null || !StringUtils.hasText(user.getUserId())) {
            return null;
        }
        return resolveScope(user.getUserId().trim());
    }

    /** 当前登录人是否限定麻塘湖数据范围 */
    public boolean isMthScoped() {
        return SCOPE_MTH.equals(currentScope());
    }

    private String resolveScope(String userId) {
        CachedScope cached = scopeCache.get(userId);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expireAt > now) {
            return cached.scope;
        }
        String scope = null;
        boolean cacheable = true;
        try {
            List<String> deptCodes = userScopeMapper.selectDeptCodesByUserId(userId);
            if (containsCode(deptCodes, mthDeptCode)) {
                scope = SCOPE_MTH;
            }
            if (scope == null) {
                List<String> roleCodes = userScopeMapper.selectRoleCodesByUserId(userId);
                if (containsCode(roleCodes, mthRoleCode)) {
                    scope = SCOPE_MTH;
                }
            }
        } catch (Exception e) {
            // 查询失败不写缓存，避免瞬时异常把数据范围判定错误固化 5 分钟
            cacheable = false;
            log.warn("数据范围判定失败 userId={}，按未限定处理：{}", userId, e.getMessage());
        }
        if (cacheable) {
            scopeCache.put(userId, new CachedScope(scope, now + CACHE_TTL_MS));
        }
        log.info("数据范围判定 userId={}, dataScope={}", userId, scope);
        return scope;
    }

    private boolean containsCode(List<String> codes, String configured) {
        if (codes == null || codes.isEmpty() || !StringUtils.hasText(configured)) {
            return false;
        }
        Set<String> targets = new LinkedHashSet<>();
        for (String part : configured.split(",")) {
            String v = part.trim();
            if (!v.isEmpty()) {
                targets.add(v);
            }
        }
        for (String code : codes) {
            if (code != null && targets.contains(code.trim())) {
                return true;
            }
        }
        return false;
    }

    private static final class CachedScope {
        final String scope;
        final long expireAt;

        CachedScope(String scope, long expireAt) {
            this.scope = scope;
            this.expireAt = expireAt;
        }
    }
}
